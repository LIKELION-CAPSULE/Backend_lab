package com.capsule.session.service;

import static com.capsule.session.domain.SessionEvent.AWAY;
import static com.capsule.session.domain.SessionEvent.IDLE_TALK;
import static com.capsule.session.domain.SessionEvent.PRESENT;
import static com.capsule.session.domain.SessionEvent.RETURN;

import com.capsule.common.error.ApiException;
import com.capsule.common.error.CommonErrorCode;
import com.capsule.common.ratelimit.RateLimiter;
import com.capsule.common.time.KstDay;
import com.capsule.content.api.AvatarQuery;
import com.capsule.content.api.BackgroundQuery;
import com.capsule.content.api.CharacterQuery;
import com.capsule.content.api.ClosingVoiceQuery;
import com.capsule.content.api.ContentTypes.AvatarInfo;
import com.capsule.content.api.ContentTypes.BackgroundInfo;
import com.capsule.content.api.ContentTypes.CharacterInfo;
import com.capsule.content.api.ContentTypes.MateInfo;
import com.capsule.content.api.ContentTypes.ModelInfo;
import com.capsule.content.api.ContentTypes.OutfitInfo;
import com.capsule.content.api.ContentTypes.Reaction;
import com.capsule.content.api.ContentTypes.UnlockInfo;
import com.capsule.content.api.MateQuery;
import com.capsule.content.api.OutfitQuery;
import com.capsule.content.api.ReactionQuery;
import com.capsule.content.api.UnlockQuery;
import com.capsule.credit.api.CreditQuery;
import com.capsule.relation.api.RelationCommands;
import com.capsule.relation.api.RelationQuery;
import com.capsule.relation.api.RelationTypes.IntimacySettlement;
import com.capsule.session.api.ConnectionEndedEvent;
import com.capsule.session.api.ConnectionOpeningHandler;
import com.capsule.session.api.ConnectionOpeningHandler.Opening;
import com.capsule.session.api.ConnectionStartedEvent;
import com.capsule.session.api.SessionClosingHandler;
import com.capsule.session.api.SessionTypes.SessionClosing;
import com.capsule.session.config.SessionProperties;
import com.capsule.session.domain.ConnectionTimes;
import com.capsule.session.domain.MateConnection;
import com.capsule.session.domain.SessionErrorCode;
import com.capsule.session.domain.SessionEvent;
import com.capsule.session.dto.BackgroundView;
import com.capsule.session.dto.EndRequest;
import com.capsule.session.dto.EventRequest;
import com.capsule.session.dto.EventResponse;
import com.capsule.session.dto.Figure;
import com.capsule.session.dto.HeartbeatRequest;
import com.capsule.session.dto.HeartbeatResponse;
import com.capsule.session.dto.HomeResponse;
import com.capsule.session.dto.IntimacyView;
import com.capsule.session.dto.IntroView;
import com.capsule.session.dto.Me;
import com.capsule.session.dto.OutfitView;
import com.capsule.session.dto.ReactionView;
import com.capsule.session.dto.ReferralRewardView;
import com.capsule.session.dto.ReportResponse;
import com.capsule.session.dto.ResumeResponse;
import com.capsule.session.dto.StartRequest;
import com.capsule.session.dto.StartResponse;
import com.capsule.session.repository.MateConnectionRepository;
import com.capsule.session.repository.SessionEventRepository;
import com.capsule.user.api.ActiveSessionLookup;
import com.capsule.user.api.BetaFeedbackQuery;
import com.capsule.user.api.NotificationCommands;
import com.capsule.user.api.ReferralRewards;
import com.capsule.user.api.UserQuery;
import com.capsule.user.api.UserSettingsQuery;
import com.capsule.user.api.UserTypes.ReferralReward;
import com.capsule.user.api.UserTypes.UserProfile;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

/** 연결 (api.md 11 · 16~18 · 21~23). 자바 이름(Session)은 정리 PR에서 Connection으로 바꾼다 */
@Service
@RequiredArgsConstructor
public class SessionService {

    private static final Logger log = LoggerFactory.getLogger(SessionService.class);
    /** 만 19세 미만 하루 연결 시간 (PRD 8장, 제타와 같은 기준) */
    private static final int MINOR_DAILY_SECONDS = 3 * 60 * 60;
    /** 프론트가 고를 수 있는 끝 종류. AUTO_CLOSED는 서버 배치만 (api.md 22) */
    private static final Set<String> CLIENT_END_TYPES = Set.of(
            MateConnection.NORMAL, MateConnection.AUTO_AWAY, MateConnection.MINOR_LIMIT, MateConnection.CANCELLED);

    private final MateConnectionRepository sessions;
    private final SessionEventRepository events;
    private final UserQuery users;
    private final UserSettingsQuery userSettings;
    private final AvatarQuery avatars;
    private final MateQuery mates;
    private final BackgroundQuery backgrounds;
    private final OutfitQuery outfits;
    private final CharacterQuery characters;
    private final ReactionQuery reactions;
    private final UnlockQuery unlocks;
    private final NotificationCommands notifications;
    private final CreditQuery credits;
    private final RelationQuery relationQuery;
    private final RelationCommands relationCommands;
    private final SessionClosingHandler closingHandler;
    private final ConnectionOpeningHandler openingHandler;
    private final ActiveSessionLookup activeSessions;
    private final ReferralRewards referralRewards;
    private final BetaFeedbackQuery betaFeedback;
    private final ClosingVoiceQuery closingVoices;
    private final TransactionTemplate tx;
    private final Clock clock;
    private final SessionProperties props;
    private final ApplicationEventPublisher publisher;
    private final StringRedisTemplate redis;
    private final RateLimiter rateLimiter;

    /** 자동 마감 잠금: 배치 간격(기본 10분)보다 짧게 */
    private static final Duration AUTO_CLOSE_LOCK = Duration.ofMinutes(9);

    // ---- 11 홈

    @Transactional(readOnly = true)
    public HomeResponse home(long userId) {
        List<HomeResponse.MateCard> list = mates.activeMates().stream()
                .map(m -> new HomeResponse.MateCard(
                        m.id(),
                        m.name(),
                        m.oneLiner(),
                        m.ageRating(),
                        m.hashtags() == null ? List.of() : m.hashtags(),
                        m.cardImageUrl(),
                        m.comingSoon()))
                .toList();
        HomeResponse.LastMate lastMate = sessions.lastConnection(userId) // 취소한 연결은 빼고 (22 '취소')
                .flatMap(s -> mates.find(s.characterId()))
                .filter(MateInfo::active) // 비활성이 된 메이트로 '다시 연결하기'를 띄우지 않게
                .map(m -> new HomeResponse.LastMate(m.id(), m.name(), m.illustrationUrl()))
                .orElse(null);
        Instant[] day = today();
        return new HomeResponse(
                sessions.homePresentSeconds(userId, day[0], day[1]), // 취소한 연결은 빼고 (22 '취소')
                sessions.homeConnectedSeconds(userId, day[0], day[1]),
                activeSessions.find(userId).orElse(null),
                lastMate,
                list);
    }

    // ---- 16 연결 시작 · 17 이어하기

    /** 16 · 이어하기 팝업: 진행 중인 연결이 이미 있음 */
    public static ApiException alreadyInProgress(long connectionId) {
        return new ApiException(SessionErrorCode.CONNECTION_ALREADY_IN_PROGRESS, Map.of("connectionId", connectionId));
    }

    /** 동시 시작이 유니크 인덱스에 막혔을 때 먼저 만들어진 연결 */
    @Transactional(readOnly = true)
    public Optional<Long> inProgressSessionId(long userId) {
        return sessions.findByUserIdAndEndedAtIsNull(userId).map(MateConnection::getId);
    }

    @Transactional
    public StartResponse start(long userId, StartRequest req) {
        MateInfo mate = mates.find(req.mateId())
                .filter(MateInfo::active)
                .orElseThrow(() -> new ApiException(SessionErrorCode.MATE_NOT_FOUND));
        // 준비 중이면 막는다. 모델 없는 메이트는 준비 중일 때만 있다(schema CHECK)지만 화면을 못 그리니 같이 막음
        if (mate.comingSoon() || mate.model() == null) {
            throw new ApiException(SessionErrorCode.MATE_COMING_SOON);
        }
        CharacterInfo character = character(mate.id());
        UserProfile user = user(userId);
        if (user.onboardingRequired()) {
            throw new ApiException(SessionErrorCode.ONBOARDING_REQUIRED);
        }
        sessions.findByUserIdAndEndedAtIsNull(userId).ifPresent(s -> {
            throw alreadyInProgress(s.getId());
        });
        Integer minorRemaining = minorRemaining(user, null);
        if (minorRemaining != null && minorRemaining <= 0) {
            throw new ApiException(SessionErrorCode.MINOR_DAILY_LIMIT);
        }
        // 동시에 두 번 시작하면 부분 유니크 인덱스(사용자당 진행 중 연결 하나)가 막는다 → 컨트롤러가 409로 바꿈
        MateConnection s = sessions.save(new MateConnection(userId, character.id(), now()));
        boolean firstMeet = !sessions.metEarlier(userId, character.id(), s.getId()); // 취소한 연결은 만난 걸로 안 셈
        relationCommands.meet(userId, character.id());
        // 장면(에피소드)을 여기서 정한다: 장면에 배경 · 의상이 붙어 있으면 그 배경 · 의상으로 시작 (ADR 0041)
        Opening opening = openingHandler.open(s.getId(), userId, character.id());
        if (opening.background() != null) sessions.updateBackground(s.getId(), opening.background());
        Optional<OutfitInfo> outfit = outfits.find(character.id(), opening.outfit());
        AvatarInfo avatar = avatar(user);
        int stage = relationQuery.stage(userId, character.id());
        // 운영 신호 (ADR 0056): 같은 트랜잭션이라 시작이 롤백되면 이벤트도 남지 않음
        publisher.publishEvent(new ConnectionStartedEvent(
                userId, s.getId(), character.id(), mate.name(), opening.episode(), stage, firstMeet, s.getStartedAt()));
        return new StartResponse(
                s.getId(),
                s.getStartedAt(),
                figure(character, outfit),
                figure(avatar),
                me(user, avatar),
                userSettings.settings(userId),
                now(),
                firstMeet,
                greeting(character.id(), opening),
                minorRemaining,
                stageNow(mate, stage),
                credits.current(userId),
                backgroundViews(character.id()),
                currentBackground(character.id(), opening.background()),
                opening.episode(),
                outfit.map(OutfitView::of).orElse(null),
                IntroView.of(opening.intro())); // 이 장면으로 처음이면 도입 나레이션 (dialogue가 판단, 2026-12-03)
    }

    // ---- 배경 (2026-11-23, ADR 0032)

    private List<BackgroundView> backgroundViews(long mateId) {
        return backgrounds.backgrounds(mateId).stream().map(BackgroundView::of).toList();
    }

    /** 저장된 code가 지금 목록에 없으면(지운 배경) 기본 배경. 배경이 없는 메이트면 null */
    private String currentBackground(long mateId, String saved) {
        return backgrounds.current(mateId, saved).map(BackgroundInfo::code).orElse(null);
    }

    // ---- 친밀도 (2026-11-23 5단계)

    private static IntimacyView.Now stageNow(MateInfo mate, int stage) {
        return new IntimacyView.Now(stage, stageName(mate, stage));
    }

    /** 단계 이름은 메이트마다 다름 (characters.stage_names). 없으면 null. 내 메이트 · 내 기록(RecordService)도 쓴다 */
    public static String stageName(MateInfo mate, int stage) {
        List<String> names = mate == null ? List.of() : mate.stageNames();
        return names != null && stage >= 1 && stage <= names.size() ? names.get(stage - 1) : null;
    }

    private IntimacyView intimacy(long characterId, IntimacySettlement r) {
        MateInfo mate = mates.find(characterId).orElse(null);
        List<IntimacyView.Unlocked> unlocked = unlockedBetween(characterId, r.stageBefore(), r.stageAfter());
        return new IntimacyView(
                r.stageBefore(),
                r.stageAfter(),
                stageName(mate, r.stageAfter()),
                r.stageUp(),
                r.creditedSeconds(),
                r.nextStageSeconds(),
                r.stageProgress(),
                unlocked);
    }

    /** 친밀도 마지막 단계 (명세 37 · 22: 5단계) */
    private static final int MAX_STAGE = 5;

    /** 이 단계 사이에서 열리는 해금 콘텐츠 (22 relation.unlocked · 21 stageUp.unlocked) */
    private List<IntimacyView.Unlocked> unlockedBetween(long characterId, int after, int upTo) {
        return unlocks.between(characterId, after, upTo).stream()
                .map(u -> new IntimacyView.Unlocked(
                        u.type(), u.title(), u.unlockStage(), u.expressionName(), u.assetUrl()))
                .toList();
    }

    /**
     * 21 stageUp (SCR-56, 2026-11-24): 이 연결의 함께한 시간을 지금 정산한다면 단계가 오르는지 미리 본다.
     * 알린 단계는 connections.notified_stage에 남겨 단계마다 한 번만. 실제 정산 · 해금 기록은 22에서
     */
    private HeartbeatResponse.StageUp stageUp(MateConnection s, ConnectionTimes t, Instant now) {
        if (s.getNotifiedStage() != null && s.getNotifiedStage() >= MAX_STAGE) return null; // 더 오를 단계 없음
        long mateId = s.characterId();
        int start = relationQuery.stage(s.getUserId(), mateId);
        if (start >= MAX_STAGE) return null;
        int preview = relationQuery.previewStage(s.getUserId(), mateId, now, t.connected());
        if (preview <= start || sessions.raiseNotifiedStage(s.getId(), start, preview) == 0) return null;
        int before = s.getNotifiedStage() == null ? start : Math.max(start, s.getNotifiedStage());
        MateInfo mate = mates.find(mateId).orElse(null);
        return new HeartbeatResponse.StageUp(
                preview, stageName(mate, preview), unlockedBetween(mateId, before, preview));
    }

    @Transactional
    public ResumeResponse resume(long userId, long sessionId) {
        MateConnection s = inProgress(userId, sessionId);
        // 끊긴 구간에 이벤트는 넣지 않는다. 생존 신호만 갱신해 자동 마감을 미룬다
        s.heartbeat(now());
        UserProfile user = user(userId);
        AvatarInfo avatar = avatar(user);
        ConnectionTimes t = s.lastHeartbeatTimes();
        // 장면은 시작 때 이 연결에 고정돼 있어 다시 불러도 같은 장면 · 의상 (ADR 0041)
        Opening opening = openingHandler.open(s.getId(), userId, s.characterId());
        Optional<OutfitInfo> outfit = outfits.find(s.characterId(), opening.outfit());
        return new ResumeResponse(
                s.getId(),
                figure(character(s.characterId()), outfit),
                figure(avatar),
                me(user, avatar),
                t.connected(),
                t.present(),
                t.cameraOn(),
                t.pip(),
                s.getTapCount(),
                minorRemaining(user, s),
                now(),
                backgroundViews(s.characterId()),
                currentBackground(s.characterId(), s.getBackgroundCode()),
                opening.episode(),
                outfit.map(OutfitView::of).orElse(null));
    }

    // ---- 18 상태 기록 · 21 heartbeat

    /** 18 요청 제한 (api.md 18): 이벤트마다 이 연결의 이벤트 전부를 다시 읽어서, 끝없이 보내면 DB가 느려진다 */
    private static final int EVENTS_PER_MINUTE = 60;

    /** Redis가 안 되면 통과: 이벤트를 잃으면 자리 비움 · 복귀 시간이 틀어진다 (18은 원래 Redis 없이 됐다) */
    private boolean eventsWithinLimit(long userId) {
        try {
            return rateLimiter.tryAcquire("rate:event:" + userId, EVENTS_PER_MINUTE, Duration.ofMinutes(1));
        } catch (RuntimeException e) {
            log.warn("상태 기록 횟수를 셀 수 없어 통과 ({})", e.toString());
            return true;
        }
    }

    /** 횟수 제한(Redis)은 트랜잭션 밖에서: Redis가 느리면 DB 연결을 쥔 채 기다렸다 (풀 5) */
    public EventResponse recordEvent(long userId, long sessionId, EventRequest req) {
        if (!eventsWithinLimit(userId)) throw new ApiException(CommonErrorCode.TOO_MANY_REQUESTS);
        return tx.execute(status -> saveEvent(userId, sessionId, req));
    }

    private EventResponse saveEvent(long userId, long sessionId, EventRequest req) {
        MateConnection s = inProgress(userId, sessionId);
        String type = req.type();
        if (type == null || !SessionEvent.TYPES.contains(type) || req.occurredAt() == null) {
            throw new ApiException(SessionErrorCode.INVALID_EVENT);
        }
        // 프론트 시계가 조금 늦으면 시작 직후 이벤트가 연결 시작보다 앞설 수 있어서, 거절하지 않고 시작 시각으로 맞춘다
        Instant occurredAt = req.occurredAt().isBefore(s.getStartedAt()) ? s.getStartedAt() : req.occurredAt();
        Instant at = occurredAt.truncatedTo(ChronoUnit.MICROS); // DB 정밀도와 맞춰야 재전송이 같은 값으로 걸린다
        List<SessionEvent> list = events.findBySessionIdOrderByOccurredAtAscIdAsc(s.getId());
        Optional<SessionEvent> duplicate = list.stream()
                .filter(e -> e.getType().equals(type) && e.getOccurredAt().equals(at))
                .findFirst();
        if (duplicate.isPresent()) {
            // 재전송: 처음과 같은 반응 (강도는 그 이벤트까지의 자리 비움 횟수)
            SessionEvent e = duplicate.get();
            List<SessionEvent> upTo =
                    list.stream().filter(x -> x.getId() <= e.getId()).toList();
            return new EventResponse(e.getId(), reactionOf(s, type, upTo), false);
        }
        SessionEvent saved = events.save(new SessionEvent(s.getId(), type, at));
        List<SessionEvent> upTo = new ArrayList<>(list);
        upTo.add(saved);
        return new EventResponse(saved.getId(), reactionOf(s, type, upTo), true);
    }

    /**
     * 생존 신호는 값이 잘못돼도 항상 갱신한다 (아니면 연결 중인데 끊긴 연결이 됨). 값은 맞을 때만 저장.
     * 400을 여기서 던지면 갱신까지 롤백되므로, 맞으면 응답 · 틀리면 빈 값을 돌려주고 컨트롤러가 400으로 바꾼다
     */
    @Transactional
    public Optional<HeartbeatResponse> heartbeat(long userId, long sessionId, HeartbeatRequest req) {
        MateConnection s = inProgress(userId, sessionId);
        Instant now = now();
        Optional<ConnectionTimes> t = req == null || !MateConnection.validTaps(req.tapCount())
                ? Optional.empty()
                : times(s, req.connectedSeconds(), req.presentSeconds(), req.cameraOnSeconds(), req.pipSeconds(), now);
        if (t.isEmpty()) {
            s.heartbeat(now);
            return Optional.empty();
        }
        s.heartbeat(now, t.get());
        s.recordTaps(req.tapCount()); // 쓰다듬기 누적 (api.md 21, 2026-12-01)
        return Optional.of(new HeartbeatResponse(minorRemaining(user(userId), s), now, stageUp(s, t.get(), now)));
    }

    public static ApiException invalidConnectionTime() {
        return new ApiException(SessionErrorCode.INVALID_CONNECTION_TIME);
    }

    // ---- 22 연결 끊기 · 23 연결 기록 · 자동 마감

    /**
     * 대화 마무리(LLM)는 DB 연결을 잡지 않게 트랜잭션 밖에서 먼저 만들고, 잠금 · 검증 · 저장은 한 트랜잭션에서 한다.
     * 그사이 다른 요청이 먼저 끊으면 초안은 버려지고 이미 끝난 연결의 기록을 돌려준다.
     */
    public ReportResponse end(long userId, long sessionId, EndRequest req) {
        String endType = req.endType() == null ? MateConnection.NORMAL : req.endType();
        if (!CLIENT_END_TYPES.contains(endType)) {
            throw new ApiException(CommonErrorCode.INVALID_REQUEST);
        }
        // 짧은 트랜잭션으로 미리 읽고(잠금 없음) 바로 연결을 돌려준다. 틀린 요청에는 LLM을 부르지 않게 검증도 먼저
        SessionClosing closing = tx.execute(status -> {
            MateConnection s = owned(sessions.findById(sessionId), userId);
            if (!s.inProgress()) return null;
            ConnectionTimes t = requireTimes(s, req, now());
            // 취소(22 '취소')는 완료 대사 · 흐름 카드를 만들지 않으므로 LLM도 부르지 않는다
            return MateConnection.CANCELLED.equals(endType) ? null : closingOf(s, endType, t.connected());
        });
        SessionClosingHandler.Draft draft = closing == null ? null : closingHandler.draft(closing);
        return tx.execute(status -> endLocked(userId, sessionId, req, endType, draft));
    }

    private ReportResponse endLocked(
            long userId, long sessionId, EndRequest req, String endType, SessionClosingHandler.Draft draft) {
        MateConnection s = owned(sessions.findWithLockById(sessionId), userId);
        if (!s.inProgress()) {
            return reread(s);
        }
        Instant now = now();
        // 본문은 1단계에서 이미 맞았다. 그사이(마무리 초안을 쓰는 몇 초) heartbeat가 더 큰 연결 시간을 남겼으면 본문이 '줄어든 값'이 돼
        // 400으로 실패하고 연결이 안 닫혔다 → 그 heartbeat 값(더 나중 값)으로 끊는다 (12/2)
        ConnectionTimes t = times(
                        s, req.connectedSeconds(), req.presentSeconds(), req.cameraOnSeconds(), req.pipSeconds(), now)
                .orElseGet(s::lastHeartbeatTimes);
        s.recordTaps(req.tapCount()); // 쓰다듬기 누적 (api.md 22, 없으면 마지막 heartbeat 값 그대로)
        return close(s, now, endType, t, draft);
    }

    @Transactional(readOnly = true)
    public ReportResponse report(long userId, long sessionId) {
        MateConnection s = owned(sessions.findById(sessionId), userId);
        if (s.inProgress()) {
            throw new ApiException(SessionErrorCode.CONNECTION_IN_PROGRESS);
        }
        return reread(s);
    }

    /** 이미 끝난 연결: 22를 다시 눌러도 23과 같은 결과 */
    private ReportResponse reread(MateConnection s) {
        return toReport(
                s,
                relationQuery.intimacyOf(s.getUserId(), s.characterId(), s.getId()),
                referralRewards.rewardOf(s.getUserId(), s.getId()));
    }

    /** heartbeat가 auto-close-after(6h)보다 오래 없는 연결을 마지막 heartbeat 시각 · 값으로 닫는다 (api.md 21) */
    // 서버가 여러 대여도 한 대만 돈다 (ADR 0056): Redis 잠금, 다음 배치 전에 풀린다. Redis가 안 되면 그냥 돈다
    // (다시 확인하고 닫아 결과는 맞다. 마무리 LLM이 두 번 돌 수 있을 뿐)
    @Scheduled(fixedDelayString = "${capsule.session.auto-close-interval:PT10M}")
    public void autoCloseStale() {
        try {
            if (!Boolean.TRUE.equals(redis.opsForValue().setIfAbsent("session:auto-close", "1", AUTO_CLOSE_LOCK)))
                return;
        } catch (RuntimeException e) {
            log.warn("자동 마감 잠금 실패, 잠금 없이 진행: {}", e.toString());
        }
        Instant cutoff = now().minus(props.autoCloseAfter());
        for (long id : sessions.findStaleIds(cutoff)) {
            try {
                // 연결 끊기와 같이 대화 마무리(LLM)는 트랜잭션 밖에서 먼저
                SessionClosing closing = tx.execute(status -> {
                    MateConnection s = sessions.findById(id).orElseThrow();
                    return stale(s, cutoff)
                            ? closingOf(
                                    s,
                                    MateConnection.AUTO_CLOSED,
                                    s.lastHeartbeatTimes().connected())
                            : null;
                });
                SessionClosingHandler.Draft draft = closing == null ? null : closingHandler.draft(closing);
                tx.executeWithoutResult(status -> {
                    MateConnection s = sessions.findWithLockById(id).orElseThrow();
                    if (stale(s, cutoff)) {
                        close(s, lastAlive(s), MateConnection.AUTO_CLOSED, s.lastHeartbeatTimes(), draft);
                    }
                });
            } catch (RuntimeException e) {
                log.warn("연결 {} 자동 마감 실패, 다음 배치에서 다시 시도", id, e); // 하나가 실패해도 나머지는 닫히게
            }
        }
    }

    /** 그 사이 끊겼거나 이어하기했으면 false */
    private static boolean stale(MateConnection s, Instant cutoff) {
        return s.inProgress() && lastAlive(s).isBefore(cutoff);
    }

    private static Instant lastAlive(MateConnection s) {
        return s.getLastHeartbeatAt() != null ? s.getLastHeartbeatAt() : s.getStartedAt();
    }

    private ReportResponse close(
            MateConnection s, Instant endedAt, String endType, ConnectionTimes t, SessionClosingHandler.Draft draft) {
        List<SessionEvent> list = events.findBySessionIdOrderByOccurredAtAscIdAsc(s.getId());
        // 자리 비움은 이벤트로 세고, 카메라를 켰는데 얼굴이 안 보인 시간을 넘지 않게
        int away = Math.min(AwayTime.awaySeconds(list, endedAt), t.cameraOn() - t.present());
        int returns =
                (int) list.stream().filter(e -> RETURN.equals(e.getType())).count();
        s.close(endedAt, endType, t, Math.max(0, away), returns);
        long characterId = s.characterId();
        if (s.cancelled()) {
            // 전화 받기 연출 중 취소 (api.md 22 '취소'): 끝난 것으로만 저장. 친밀도 정산 · 해금 · 알림 · 완료 대사 · 초대 보상 없음
            IntimacySettlement kept = relationQuery.intimacyOf(s.getUserId(), characterId, s.getId());
            int stage = relationQuery.stage(s.getUserId(), characterId); // 정산 기록이 없어도 지금 단계 (1~5)
            publishEnded(s, endedAt, stage, stage);
            return toReport(s, kept, Optional.empty());
        }
        IntimacySettlement settlement = relationCommands.settleIntimacy(
                s.getUserId(), characterId, s.getId(), endedAt, t.present(), t.connected());
        publishEnded(s, endedAt, settlement.stageBefore(), settlement.stageAfter());
        if (settlement.stageUp()) {
            List<Long> opened = unlocks.between(characterId, settlement.stageBefore(), settlement.stageAfter()).stream()
                    .map(UnlockInfo::id)
                    .toList();
            relationCommands.recordUnlocks(s.getUserId(), opened);
            // 알림 (43 STAGE_UP, ADR 0035): 같은 트랜잭션이라 끊기가 롤백되면 알림도 남지 않음
            MateInfo mate = mates.find(characterId).orElse(null);
            notifications.stageUp(
                    s.getUserId(),
                    s.getId(),
                    mate == null ? "메이트" : mate.name(),
                    settlement.stageAfter(),
                    stageName(mate, settlement.stageAfter()),
                    !opened.isEmpty());
        }
        s.recordClosingLine(closingHandler.close(closingOf(s, endType, t.connected()), draft));
        // 초대 보상 (22 '서버가 하는 일' 7): 코드를 입력한 뒤 처음 끝나는 연결. 크레딧 잠금이라 맨 끝에
        Optional<ReferralReward> reward = referralRewards.qualify(s.getUserId(), s.getId());
        return toReport(s, settlement, reward);
    }

    /** 운영 신호 (ADR 0056): 끊기 트랜잭션 안이라 롤백되면 남지 않음 */
    private void publishEnded(MateConnection s, Instant endedAt, int stageBefore, int stageAfter) {
        publisher.publishEvent(new ConnectionEndedEvent(
                s.getUserId(),
                s.getId(),
                s.characterId(),
                s.getEndType(),
                s.getConnectedSeconds(),
                s.getPresentSeconds(),
                s.getAwaySeconds(),
                s.getMessageCount(),
                s.getReturnCount(),
                s.getTapCount(),
                stageBefore,
                stageAfter,
                endedAt));
    }

    /** 초안 · 저장 둘 다 이걸로 만든다 */
    private SessionClosing closingOf(MateConnection s, String endType, int connectedSeconds) {
        return new SessionClosing(
                s.getId(),
                s.getUserId(),
                s.characterId(),
                character(s.characterId()).name(),
                endType,
                connectedSeconds);
    }

    private ReportResponse toReport(MateConnection s, IntimacySettlement settlement, Optional<ReferralReward> reward) {
        long characterId = s.characterId();
        CharacterInfo c = character(characterId);
        Optional<MateInfo> mate = mates.find(characterId);
        // 기록 화면도 통화 때의 장면 · 의상으로 (16 · 17과 같은 기준). 읽기만 한다 (2026-12-01)
        Opening opening = openingHandler.fixed(s.getId(), characterId);
        return new ReportResponse(
                s.getId(),
                s.getStartedAt(),
                s.getEndedAt(),
                s.getEndType(),
                s.getConnectedSeconds(),
                s.getPresentSeconds(),
                s.getAwaySeconds(),
                s.getCameraOnSeconds(),
                s.getMessageCount(),
                s.getReturnCount(),
                s.getTapCount(),
                // 첫 만남: 이보다 앞선(취소 아닌) 연결이 없음. 취소한 연결 자체는 만남이 아님 (16 · 22, 2026-12-01)
                !s.cancelled() && !sessions.metEarlier(s.getUserId(), characterId, s.getId()),
                new ReportResponse.MateRef(
                        characterId,
                        c.name(),
                        mate.map(MateInfo::illustrationUrl).orElse(null),
                        mate.map(MateInfo::myRole).orElse(null)),
                opening.episode(),
                outfits.find(characterId, opening.outfit()).map(OutfitView::of).orElse(null),
                intimacy(characterId, settlement),
                s.getClosingLine(),
                // 미리 녹음한 한마디 음성: 문장이 표와 같을 때만 (api.md 22 '한마디 음성'). 저장하지 않고 응답 때 찾는다
                s.getClosingLine() == null
                        ? null
                        : closingVoices
                                .audioUrl(characterId, s.getClosingLine())
                                .orElse(null),
                reward.map(r -> new ReferralRewardView(r.amount())).orElse(null),
                betaFeedback.ratingAvailableToday(s.getUserId())); // 23 SCR-55 평가 카드
    }

    // ---- 도우미

    /** 22: 21과 같은 검사 */
    private static ConnectionTimes requireTimes(MateConnection s, EndRequest req, Instant now) {
        if (!MateConnection.validTaps(req.tapCount())) {
            throw invalidConnectionTime(); // 21과 같은 검사 (0 ≤ tapCount ≤ 100,000)
        }
        return times(s, req.connectedSeconds(), req.presentSeconds(), req.cameraOnSeconds(), req.pipSeconds(), now)
                .orElseThrow(SessionService::invalidConnectionTime);
    }

    /**
     * 21 · 22: 0 ≤ present ≤ cameraOn ≤ connected ≤ 시작부터 지난 시간, pip ≤ connected.
     * 누적값이라 마지막 heartbeat의 연결 시간보다 줄어들 수 없다 (줄여 보내 청소년 3시간을 늘리지 못하게)
     */
    private static Optional<ConnectionTimes> times(
            MateConnection s, Integer connected, Integer present, Integer cameraOn, Integer pip, Instant now) {
        long elapsed = Duration.between(s.getStartedAt(), now).toSeconds();
        boolean notBackwards =
                connected == null || connected >= s.lastHeartbeatTimes().connected();
        return notBackwards && ConnectionTimes.valid(connected, present, cameraOn, pip, elapsed)
                ? Optional.of(new ConnectionTimes(connected, present, cameraOn, pip))
                : Optional.empty();
    }

    /** 18 반응: PRESENT는 없음, AWAY는 몇 번째 자리 비움인지가 강도, IDLE_TALK는 IDLE */
    private ReactionView reactionOf(MateConnection s, String type, List<SessionEvent> upTo) {
        return switch (type) {
            case AWAY -> reaction(s.characterId(), AWAY, AwayTime.awayIntensity(upTo));
            case RETURN -> reaction(s.characterId(), RETURN, null);
            case IDLE_TALK -> reaction(s.characterId(), "IDLE", null);
            case PRESENT -> null;
            default -> null;
        };
    }

    /** 16 첫인사: 대사는 그 장면의 미리 쓴 첫마디(dialogue가 고름), 표정은 그 대사의 표정 → 없으면 반응표의 GREETING 표정 */
    private ReactionView greeting(long characterId, Opening opening) {
        Reaction face = opening.greetingEmotion() == null
                ? Reaction.NONE
                : reactions.pick(characterId, opening.greetingEmotion(), null);
        if (face.expression() == null) face = reactions.pick(characterId, "GREETING", null);
        return new ReactionView(
                "GREETING",
                null,
                opening.greeting(),
                face.expression() == null ? null : face.expression().name(),
                null);
    }

    private ReactionView reaction(long characterId, String trigger, Integer intensity) {
        Reaction r = reactions.pick(characterId, trigger, intensity);
        return ReactionView.of(
                trigger,
                intensity,
                r.expression() == null ? null : r.expression().name());
    }

    /**
     * 만 19세 미만이면 오늘 남은 연결 시간, 아니면 null (api.md 16 '청소년 3시간').
     * = 3시간 − (오늘 끝난 연결의 연결 시간 + 진행 중 연결의 마지막 heartbeat 연결 시간)
     */
    private Integer minorRemaining(UserProfile user, MateConnection current) {
        if (!user.minor()) {
            return null;
        }
        Instant[] day = today();
        int used = sessions.connectedSecondsEndedBetween(user.id(), day[0], day[1]);
        if (current != null && current.inProgress()) {
            used += current.lastHeartbeatTimes().connected();
        }
        return Math.max(0, MINOR_DAILY_SECONDS - used);
    }

    /** 오늘(0시 기준)의 [시작, 끝) */
    private Instant[] today() {
        LocalDate day = KstDay.dayOf(now());
        return new Instant[] {KstDay.startOf(day), KstDay.startOf(day.plusDays(1))};
    }

    /** 남의 연결도 없는 연결과 똑같이 404 */
    private static MateConnection owned(Optional<MateConnection> found, long userId) {
        return found.filter(s -> s.getUserId() == userId)
                .orElseThrow(() -> new ApiException(SessionErrorCode.CONNECTION_NOT_FOUND));
    }

    private MateConnection inProgress(long userId, long sessionId) {
        MateConnection s = owned(sessions.findWithLockById(sessionId), userId);
        if (!s.inProgress()) {
            throw new ApiException(SessionErrorCode.CONNECTION_ENDED);
        }
        return s;
    }

    private UserProfile user(long userId) {
        return users.find(userId).orElseThrow(() -> new ApiException(CommonErrorCode.UNAUTHORIZED));
    }

    private AvatarInfo avatar(UserProfile user) {
        return avatars.find(user.avatarId()).orElseThrow();
    }

    private CharacterInfo character(long characterId) {
        return characters.find(characterId).orElseThrow();
    }

    /** 메이트 그림 · 모델. 이 장면의 의상에 모델이 있으면 그 모델 (ADR 0041) */
    private static Figure figure(CharacterInfo c, Optional<OutfitInfo> outfit) {
        return figure(
                c.id(),
                c.name(),
                c.profileImageUrl(),
                outfit.map(OutfitInfo::model).orElse(c.model()));
    }

    private static Figure figure(AvatarInfo a) {
        return figure(a.id(), a.name(), a.thumbnailUrl(), a.model());
    }

    private static Figure figure(long id, String name, String image, ModelInfo m) {
        return new Figure(
                id,
                name,
                image,
                m.format(),
                m.modelJsonUrl(),
                m.scale(),
                m.offsetX(),
                m.offsetY(),
                m.engineUrl(),
                m.playerUrl(),
                m.reactionsUrl());
    }

    private static Me me(UserProfile user, AvatarInfo avatar) {
        return new Me(user.nickname(), user.honorific(), avatar.thumbnailUrl());
    }

    /** DB(timestamptz) 정밀도에 맞춰 응답 값과 저장 값이 같게 */
    private Instant now() {
        return Instant.now(clock).truncatedTo(ChronoUnit.MICROS);
    }
}
