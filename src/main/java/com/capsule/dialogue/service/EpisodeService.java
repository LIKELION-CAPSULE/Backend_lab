package com.capsule.dialogue.service;

import com.capsule.common.error.ApiException;
import com.capsule.content.api.BackgroundQuery;
import com.capsule.content.api.ContentTypes.BackgroundInfo;
import com.capsule.content.api.ContentTypes.MateInfo;
import com.capsule.content.api.ContentTypes.OutfitInfo;
import com.capsule.content.api.MateQuery;
import com.capsule.content.api.OutfitQuery;
import com.capsule.dialogue.domain.ChatMessage;
import com.capsule.dialogue.domain.Conversation;
import com.capsule.dialogue.domain.DialogueErrorCode;
import com.capsule.dialogue.dto.CharacterContent;
import com.capsule.dialogue.dto.EpisodesResponse;
import com.capsule.dialogue.dto.ReactionLine;
import com.capsule.dialogue.repository.ChatMessageRepository;
import com.capsule.dialogue.repository.ConversationRepository;
import com.capsule.dialogue.repository.EpisodeChoiceRepository;
import com.capsule.relation.api.RelationQuery;
import com.capsule.session.api.ConnectionOpeningHandler.Opening;
import com.capsule.user.api.UserQuery;
import com.capsule.user.api.UserTypes.UserProfile;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

/**
 * 에피소드(장면) 해금 · 고르기 (api.md 50 · 51, ADR 0039). 해금은 친밀도 단계(E-1), 다 열린 뒤에는 사용자가 고른다.
 * 답장 · 상태 반응은 같은 규칙(CharacterContent.episodeFor)으로 장면을 정한다
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class EpisodeService {

    private final MateQuery mates;
    private final BackgroundQuery backgrounds;
    private final OutfitQuery outfits;
    private final CharacterContents contents;
    private final RelationQuery relations;
    private final UserQuery users;
    private final EpisodeChoiceRepository choices;
    private final ConversationRepository conversations;
    private final ChatMessageRepository messages;
    private final PolicyService policy;
    private final FixedLines fixedLines;
    private final Clock clock;

    /** 고른 장면 (다 열리기 전이면 무시된다: episodeFor가 거른다). 없으면 null */
    public String chosen(long userId, long characterId) {
        return choices.find(userId, characterId).orElse(null);
    }

    /** 50 */
    public EpisodesResponse list(long userId, long mateId) {
        mate(mateId);
        CharacterContent c = contents.find(mateId).orElse(null);
        int stage = relations.stage(userId, mateId);
        if (c == null || c.episodes().isEmpty()) return new EpisodesResponse(null, false, stage, java.util.List.of());
        // 장면마다 배경 · 의상 (ADR 0041): 등록된 것만 (profile의 code가 content에 없으면 null)
        Map<String, BackgroundInfo> bgs = backgrounds.backgrounds(mateId).stream()
                .collect(Collectors.toMap(BackgroundInfo::code, b -> b, (a, b) -> a));
        Map<String, OutfitInfo> fits =
                outfits.outfits(mateId).stream().collect(Collectors.toMap(OutfitInfo::code, o -> o, (a, b) -> a));
        Map<Integer, Instant> reached = relations.stageReachedAt(userId, mateId);
        return new EpisodesResponse(
                c.episodeFor(stage, chosen(userId, mateId)),
                c.allUnlocked(stage),
                stage,
                c.episodes().stream()
                        .map(e -> new EpisodesResponse.Item(
                                e.code(),
                                e.title(),
                                e.unlockAt(),
                                e.unlockAt() <= stage,
                                e.background() == null || !bgs.containsKey(e.background())
                                        ? null
                                        : look(bgs.get(e.background())),
                                e.outfit() == null || !fits.containsKey(e.outfit()) ? null : look(fits.get(e.outfit())),
                                e.place(),
                                e.summary(),
                                e.sampleLine(),
                                e.unlockAt() <= stage ? reached.get(e.unlockAt()) : null))
                        .toList());
    }

    private static EpisodesResponse.Look look(BackgroundInfo b) {
        return new EpisodesResponse.Look(b.code(), b.name(), b.imageUrl());
    }

    private static EpisodesResponse.Look look(OutfitInfo o) {
        return new EpisodesResponse.Look(o.code(), o.name(), o.imageUrl());
    }

    /**
     * 이 연결의 장면 코드: 연결 시작(16, {@link #open})이 친밀도 · 고른 것으로 정하고, 연결이 끝날 때까지 그대로.
     * 행이 없으면(이 변경 전에 시작한 연결) 처음 부른 쪽(인사 · 첫 답장)이 정한다.
     * 친밀도가 오르거나 새로 골라도 다음 접속부터 바뀐다 (2026-11-29). 에피소드 없는 캐릭터면 null
     */
    public String forConnection(long connectionId, long userId, long characterId, int stage) {
        return contents.find(characterId)
                .map(c -> c.episodeFor(stage, chosen(userId, characterId)))
                .map(code -> choices.forConnection(connectionId, userId, characterId, code))
                .orElse(null);
    }

    /**
     * 연결 시작(16) · 이어하기(17): 장면을 이 연결에 고정하고(이미 있으면 그 장면) 그 장면의 배경 · 의상 code (ADR 0041).
     * 에피소드가 없으면 모두 null
     */
    public Opening open(long connectionId, long userId, long characterId) {
        int stage = relations.stage(userId, characterId);
        String code = forConnection(connectionId, userId, characterId, stage);
        Optional<CharacterContent.Episode> episode = contents.find(characterId).flatMap(c -> c.episodeOf(code));
        Opening scene = episode.map(EpisodeService::scene).orElse(Opening.NONE);
        // 첫마디 (16 greeting.line): 그 장면의 '최초 연결 시' 대사 = 장면이 열리는 단계 묶음 (다 열린 뒤 EP01을 골라도 EP01 인사).
        // 에피소드가 없으면 친밀도 단계 묶음. 사용자마다 돌려 쓴다 (마무리 대사와 같은 단위)
        // ponytail: 이어하기(17)도 open을 불러 순번이 하나 넘어간다. 17은 첫마디를 안 쓰므로 거슬리면 시작에서만 고른다
        int lineStage = episode.map(CharacterContent.Episode::unlockAt).orElse(stage);
        return contents.next(characterId, "GREETING", null, lineStage, "user-" + userId, nickname(userId))
                .map(l -> {
                    saveGreeting(connectionId, userId, characterId, l);
                    // v10: 첫마디가 질문이면 답 기다림 (ADR 0057). 이어하기(17)는 상태가 있어 안에서 건너뛴다. 실패해도 16은 그대로
                    try {
                        policy.onGreeting(connectionId, l.content());
                    } catch (RuntimeException e) {
                        log.warn("대화 상태 저장 실패 (첫마디): {}", e.toString());
                    }
                    return scene.withGreeting(l.content(), l.emotion());
                })
                .orElse(scene);
    }

    /** 연결 기록(22 · 23): 이 연결에 고정한 장면의 배경 · 의상 code. 읽기만 하고, 고정한 장면이 없으면 NONE */
    public Opening fixed(long connectionId, long characterId) {
        return choices.ofConnection(connectionId)
                .flatMap(code -> contents.find(characterId).flatMap(c -> c.episodeOf(code)))
                .map(EpisodeService::scene)
                .orElse(Opening.NONE);
    }

    private static Opening scene(CharacterContent.Episode e) {
        return new Opening(e.code(), e.background(), e.outfit());
    }

    /**
     * 첫마디를 대화에 남긴다 (19 반응 대사와 같은 꼴: 숨긴 칸에 상황 줄 + 표정 줄. 32 기록에는 안 나감, ADR 0047 · 0053): 안 남기면
     * 첫 사용자 말에 메이트가 다시 인사했다 (독립 심사 2026-12-01). requestId는 연결마다 고정이라 이어하기(17)가 open을 다시 불러도
     * 한 행. 16 · 17은 트랜잭션 안이라 UNIQUE 예외를 여기서 잡아도 트랜잭션이 깨진다 → 먼저 찾아보고 없을 때만 저장한다
     */
    // ponytail: 같은 연결을 동시에 두 번 열면(17 겹침) 한쪽이 UNIQUE로 실패한다. 16은 사용자당 진행 중 연결 하나라 못 겹친다
    private void saveGreeting(long connectionId, long userId, long characterId, ReactionLine line) {
        UUID requestId = UUID.nameUUIDFromBytes(("greeting-" + connectionId).getBytes(StandardCharsets.UTF_8));
        Conversation conv = conversations
                .findByUserIdAndCharacterId(userId, characterId)
                .orElseGet(() -> {
                    conversations.insertIfAbsent(userId, characterId, Instant.now(clock));
                    return conversations
                            .findByUserIdAndCharacterId(userId, characterId)
                            .orElseThrow();
                });
        if (messages.findByConversationIdAndRequestIdAndSender(conv.getId(), requestId, ChatMessage.CHARACTER)
                .isPresent()) return;
        List<String> aside = new ArrayList<>();
        aside.add(MateScene.SITUATION + fixedLines.situation(characterId, "GREETING", null, Map.of()));
        if (line.emotion() != null) aside.add("표정: " + line.emotion());
        messages.save(ChatMessage.reaction(
                conv.getId(),
                connectionId,
                requestId,
                "GREETING",
                line.content(),
                String.join("\n", aside),
                Instant.now(clock)));
    }

    private String nickname(long userId) {
        return users.find(userId).map(UserProfile::nickname).orElse("");
    }

    /** 51. 다음 연결부터 그 장면 (지금 연결은 처음 정한 장면 그대로) */
    public EpisodesResponse choose(long userId, long mateId, String code) {
        mate(mateId);
        CharacterContent c = contents.find(mateId)
                .filter(x -> x.episodes().stream().anyMatch(e -> e.code().equals(code)))
                .orElseThrow(() -> new ApiException(DialogueErrorCode.EPISODE_NOT_FOUND));
        if (!c.allUnlocked(relations.stage(userId, mateId))) throw new ApiException(DialogueErrorCode.EPISODE_LOCKED);
        choices.save(userId, mateId, code, Instant.now(clock));
        return list(userId, mateId);
    }

    private void mate(long mateId) {
        mates.find(mateId)
                .filter(MateInfo::active)
                .orElseThrow(() -> new ApiException(DialogueErrorCode.MATE_NOT_FOUND));
    }
}
