package com.capsule.relation.service;

import static com.capsule.relation.api.RelationTypes.START_POINTS;

import com.capsule.common.time.ClockConfig;
import com.capsule.relation.api.RelationCommands;
import com.capsule.relation.api.RelationQuery;
import com.capsule.relation.api.RelationTypes.AffinityChange;
import com.capsule.relation.api.RelationTypes.ChatScore;
import com.capsule.relation.api.RelationTypes.IntimacyNow;
import com.capsule.relation.api.RelationTypes.IntimacySettlement;
import com.capsule.relation.api.RelationTypes.RelationView;
import com.capsule.relation.api.RelationTypes.SignalType;
import com.capsule.relation.domain.Relation;
import com.capsule.relation.domain.RelationLog;
import com.capsule.relation.domain.RelationSettlement;
import com.capsule.relation.repository.RelationLogRepository;
import com.capsule.relation.repository.RelationRepository;
import com.capsule.relation.repository.RelationSettlementRepository;
import jakarta.persistence.EntityManager;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 호감도 최종안 (2026-11-04, ADR 0022).
 * 호감도(화면에서는 빠짐): 50에서 시작, 0~100. 대화로만 바뀐다. 기록의 합 + 50 = 지금 점수.
 * 레벨: 자리 지킴 시간. 친밀도 단계: 연결 끊기 정산의 누적 인정 시간 (2026-11-23).
 */
@Service
@Transactional
@RequiredArgsConstructor
public class RelationService implements RelationQuery, RelationCommands {

    private final RelationRepository relations;
    private final RelationLogRepository logs;
    private final RelationSettlementRepository settlements;
    private final AffinityPolicy policy;
    private final Clock clock;
    private final EntityManager entityManager;

    @Override
    @Transactional(readOnly = true)
    public RelationView view(long userId, long characterId) {
        Optional<Relation> found = relations.findByUserIdAndCharacterId(userId, characterId);
        int points = found.map(Relation::points).orElse(START_POINTS);
        int connected = found.map(Relation::getTotalConnectedSeconds).orElse(0);
        int present = found.map(Relation::getTotalPresentSeconds).orElse(0);
        int level = policy.levelOf(present);
        int stage = policy.stageOf(points);
        String stageName = policy.stageName(stage);
        return new RelationView(
                characterId,
                level,
                stageName,
                points,
                connected,
                null,
                stage,
                stageName,
                present,
                policy.nextLevelSeconds(level));
    }

    @Override
    public void meet(long userId, long characterId) {
        relations.meet(userId, characterId, Instant.now(clock));
    }

    @Override
    public AffinityChange applyChatScore(
            long userId, long characterId, long sessionId, UUID requestId, ChatScore score) {
        Relation rel = lock(userId, characterId);
        Optional<RelationLog> done = logs.findByRelationIdAndRequestId(rel.getId(), requestId);
        if (done.isPresent()) return change(rel, List.of(done.get()));
        // 친밀도: 그날 대화 턴 수 (0이면 인정 절반). 재전송(위)은 세지 않는다.
        // ponytail: 점수가 0이라 기록이 안 남은 턴을 다시 받으면 한 번 더 센다 (0인지 아닌지만 보므로 영향 없음)
        relations.addChatTurn(rel.getId(), IntimacyPolicy.dayOf(Instant.now(clock)));
        int delta = AffinityPolicy.chatDelta(rel.points(), score);
        if (delta > 0) {
            Instant today = todayStart();
            // TODO(judgment): J-06 오르는 쪽 하루 상한 (임시값 chat-daily-gain-cap), 심한 말 뒤 그날 오름 멈춤
            boolean severeToday =
                    rel.getLastSevereAt() != null && !rel.getLastSevereAt().isBefore(today);
            delta = severeToday
                    ? 0
                    : Math.min(
                            delta,
                            Math.max(0, policy.props().chatDailyGainCap() - logs.chatGainSince(rel.getId(), today)));
        }
        List<RelationLog> changed = record(
                rel, "CHAT", delta, sessionId, null, requestId, score.signal().name());
        // 0점이라 기록이 남지 않아도 그날 오름 멈춤이 걸리게 따로 남긴다
        if (score.signal() == SignalType.HATE_OR_SEXUAL) {
            relations.markSevere(rel.getId(), Instant.now(clock));
            entityManager.refresh(rel);
        }
        return change(rel, changed);
    }

    // ---- 친밀도 (2026-11-23 5단계, api.md 22 '친밀도 규칙')

    @Override
    @Transactional(readOnly = true)
    public int stage(long userId, long characterId) {
        return relations
                .findByUserIdAndCharacterId(userId, characterId)
                .map(Relation::getStage)
                .orElse(1);
    }

    @Override
    public IntimacySettlement settleIntimacy(
            long userId,
            long characterId,
            long connectionId,
            Instant endedAt,
            int presentSeconds,
            int connectedSeconds) {
        Relation rel = lock(userId, characterId);
        if (settlements.findByRelationIdAndSessionId(rel.getId(), connectionId).isEmpty()) {
            LocalDate day = IntimacyPolicy.dayOf(endedAt);
            int creditedToday = relations.creditedOn(rel.getId(), day).orElse(0);
            boolean chatted = relations.chatTurnsOn(rel.getId(), day).orElse(0) > 0;
            // 대화 보너스 (ADR 0058): 그날 대화로 오른 호감도(relation_logs CHAT 합)
            int gain = logs.chatGainSince(
                    rel.getId(), day.atStartOfDay(ClockConfig.KST).toInstant());
            int credited = IntimacyPolicy.credit(connectedSeconds, creditedToday, chatted, gain);
            int stageBefore = rel.getStage();
            int stageAfter = Math.max(stageBefore, IntimacyPolicy.stageOf(rel.getCreditedSeconds() + credited));
            // 레벨 · 함께한 시간 누적은 호감도 화면(대화 · 실험실)이 아직 써서 같이 갱신한다. 연결 시간 누적은 addIntimacy
            int levelBefore = policy.levelOf(rel.getTotalPresentSeconds());
            int levelAfter = policy.levelOf(rel.getTotalPresentSeconds() + presentSeconds);
            Instant now = Instant.now(clock);
            relations.addPresent(rel.getId(), presentSeconds, levelAfter, now);
            relations.addIntimacy(rel.getId(), credited, connectedSeconds, stageAfter);
            if (credited > 0) relations.addDaily(rel.getId(), day, credited);
            settlements.save(new RelationSettlement(
                    rel.getId(),
                    connectionId,
                    presentSeconds,
                    levelBefore,
                    levelAfter,
                    credited,
                    stageBefore,
                    stageAfter,
                    now));
            entityManager.refresh(rel);
        }
        return intimacyOf(userId, characterId, connectionId);
    }

    @Override
    public void recordUnlocks(long userId, List<Long> contentIds) {
        contentIds.forEach(id -> relations.unlock(userId, id));
    }

    @Override
    @Transactional(readOnly = true)
    public IntimacySettlement intimacyOf(long userId, long characterId, long connectionId) {
        Optional<Relation> found = relations.findByUserIdAndCharacterId(userId, characterId);
        int stageNow = found.map(Relation::getStage).orElse(1);
        Optional<RelationSettlement> settled =
                found.flatMap(rel -> settlements.findByRelationIdAndSessionId(rel.getId(), connectionId));
        // 다시 읽을 때도 처음과 같게 (명세 22 · 23): 누적도 그 정산 직후 값. 정산이 없으면 지금 누적
        int total = settled.map(s -> settlements.creditedUpTo(s.getRelationId(), s.getCreatedAt(), connectionId))
                .orElseGet(() -> found.map(Relation::getCreditedSeconds).orElse(0));
        return new IntimacySettlement(
                settled.map(RelationSettlement::getStageBefore).orElse(stageNow),
                settled.map(RelationSettlement::getStageAfter).orElse(stageNow),
                settled.map(RelationSettlement::getCreditedSeconds).orElse(0),
                total,
                IntimacyPolicy.secondsToNextStage(total),
                IntimacyPolicy.stageProgress(total));
    }

    @Override
    @Transactional(readOnly = true)
    public IntimacyNow intimacyNow(long userId, long characterId) {
        Optional<Relation> found = relations.findByUserIdAndCharacterId(userId, characterId);
        int credited = found.map(Relation::getCreditedSeconds).orElse(0);
        // 저장된 stage = stageOf(누적 인정) 전제 (정산이 둘을 같이 올리고 내리지 않음). intimacyOf와 같은 계산
        return new IntimacyNow(
                found.map(Relation::getStage).orElse(1),
                credited,
                IntimacyPolicy.secondsToNextStage(credited),
                IntimacyPolicy.stageProgress(credited));
    }

    @Override
    @Transactional(readOnly = true)
    public int previewStage(long userId, long characterId, Instant at, int connectedSeconds) {
        Optional<Relation> found = relations.findByUserIdAndCharacterId(userId, characterId);
        if (found.isEmpty()) return IntimacyPolicy.stageOf(IntimacyPolicy.credit(connectedSeconds, 0, false, 0));
        Relation rel = found.get();
        // settleIntimacy와 같은 계산 (잠그지 않고 읽기만: 미리보기라 그사이 바뀌어도 22에서 다시 정산)
        LocalDate day = IntimacyPolicy.dayOf(at);
        int creditedToday = relations.creditedOn(rel.getId(), day).orElse(0);
        boolean chatted = relations.chatTurnsOn(rel.getId(), day).orElse(0) > 0;
        int gain = logs.chatGainSince(
                rel.getId(), day.atStartOfDay(ClockConfig.KST).toInstant());
        int credited = IntimacyPolicy.credit(connectedSeconds, creditedToday, chatted, gain);
        return Math.max(rel.getStage(), IntimacyPolicy.stageOf(rel.getCreditedSeconds() + credited));
    }

    @Override
    @Transactional(readOnly = true)
    public Set<Long> unlockedContentIds(long userId) {
        return Set.copyOf(relations.unlockedContentIds(userId));
    }

    @Override
    @Transactional(readOnly = true)
    public Map<Integer, Instant> stageReachedAt(long userId, long characterId) {
        Optional<Relation> relation = relations.findByUserIdAndCharacterId(userId, characterId);
        if (relation.isEmpty()) return Map.of();
        Map<Integer, Instant> out = new TreeMap<>(Map.of(1, relation.get().getFirstMetAt()));
        // 단계 N에 처음 닿은 때 = N을 넘어선 정산 중 가장 이른 시각 (한 번에 두 단계를 오를 수도 있다)
        for (RelationSettlement s : settlements.stageRaises(relation.get().getId())) {
            for (int n = s.getStageBefore() + 1; n <= s.getStageAfter(); n++) {
                out.merge(n, s.getCreatedAt(), (a, b) -> a.isBefore(b) ? a : b);
            }
        }
        return out;
    }

    /** 관계가 없으면 만들고 행을 잠근다 */
    private Relation lock(long userId, long characterId) {
        relations.insertIfAbsent(userId, characterId, Instant.now(clock));
        return relations.findLockedByUserIdAndCharacterId(userId, characterId);
    }

    private Instant todayStart() {
        return LocalDate.now(clock.withZone(ClockConfig.KST))
                .atStartOfDay(ClockConfig.KST)
                .toInstant();
    }

    /**
     * 기록 + 점수 반영 (rel도 갱신됨). 남긴 기록을 돌려준다 (없으면 빈 목록).
     * 0~100 밖으로 나가는 만큼은 자르고 실제로 바뀐 만큼만 기록한다: 그래서 기록의 합 + 50 = 지금 점수가 늘 맞는다.
     * 잘려서 0이면 기록하지 않는다 (DB delta <> 0).
     * ponytail: 0이라 기록이 없으면 같은 이벤트·요청을 다시 받았을 때 그때 점수로 다시 반영될 수 있다(재전송은 몇 초 안이라 거의 같음).
     */
    private List<RelationLog> record(
            Relation rel,
            String reason,
            int delta,
            Long sessionId,
            Long sessionEventId,
            UUID requestId,
            String signal) {
        int applied = AffinityPolicy.clamp(rel.points() + delta) - rel.points();
        if (applied == 0) return List.of();
        RelationLog log = logs.save(new RelationLog(
                rel.getId(), reason, applied, sessionId, sessionEventId, requestId, signal, Instant.now(clock)));
        relations.addPoints(rel.getId(), applied);
        entityManager.refresh(rel); // 이 행만 다시 읽는다 (컨텍스트 전체를 비우면 다른 모듈 엔티티의 변경이 사라짐)
        return List.of(log);
    }

    private AffinityChange change(Relation rel, List<RelationLog> changed) {
        return change(
                rel.points(), changed.stream().mapToInt(RelationLog::getDelta).sum(), rel.getTotalPresentSeconds());
    }

    private AffinityChange change(int points, int delta, int totalPresentSeconds) {
        int stage = policy.stageOf(points);
        return new AffinityChange(
                delta, points, policy.levelOf(totalPresentSeconds), false, stage, policy.stageName(stage));
    }
}
