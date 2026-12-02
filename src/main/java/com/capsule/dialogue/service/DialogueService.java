package com.capsule.dialogue.service;

import static com.capsule.dialogue.domain.ChatMessage.CHARACTER;
import static com.capsule.dialogue.domain.ChatMessage.USER;

import com.capsule.common.error.ApiException;
import com.capsule.common.error.CommonErrorCode;
import com.capsule.common.ratelimit.RateLimiter;
import com.capsule.common.settings.RuntimeSettings;
import com.capsule.common.time.ClockConfig;
import com.capsule.content.api.CharacterQuery;
import com.capsule.content.api.ContentTypes.CharacterInfo;
import com.capsule.content.api.ContentTypes.ExpressionRef;
import com.capsule.content.api.ContentTypes.Reaction;
import com.capsule.content.api.ReactionQuery;
import com.capsule.credit.api.CreditCommands;
import com.capsule.credit.api.CreditQuery;
import com.capsule.credit.api.CreditTypes.Credits;
import com.capsule.credit.api.CreditTypes.SpendResult;
import com.capsule.dialogue.api.DialogueEvents.ChatLimitReached;
import com.capsule.dialogue.api.DialogueEvents.MateSpoke;
import com.capsule.dialogue.api.DialogueEvents.MessageAnswered;
import com.capsule.dialogue.api.DialogueEvents.VoiceRefunded;
import com.capsule.dialogue.client.Llm;
import com.capsule.dialogue.config.DialogueProperties;
import com.capsule.dialogue.domain.ChatMessage;
import com.capsule.dialogue.domain.Conversation;
import com.capsule.dialogue.domain.ConversationRecap;
import com.capsule.dialogue.domain.DialogueErrorCode;
import com.capsule.dialogue.dto.CharacterContent;
import com.capsule.dialogue.dto.ChatInput;
import com.capsule.dialogue.dto.ChatLine;
import com.capsule.dialogue.dto.ChatMode;
import com.capsule.dialogue.dto.ChatOutcome;
import com.capsule.dialogue.dto.LlmContext;
import com.capsule.dialogue.dto.MessageRequest;
import com.capsule.dialogue.dto.MessageResponse;
import com.capsule.dialogue.dto.ReactionCharacter;
import com.capsule.dialogue.dto.ReactionLine;
import com.capsule.dialogue.dto.ReactionResponse;
import com.capsule.dialogue.repository.ChatMessageRepository;
import com.capsule.dialogue.repository.ConversationRecapRepository;
import com.capsule.dialogue.repository.ConversationRepository;
import com.capsule.relation.api.RelationCommands;
import com.capsule.relation.api.RelationQuery;
import com.capsule.relation.api.RelationTypes.AffinityChange;
import com.capsule.relation.api.RelationTypes.ChatScore;
import com.capsule.relation.api.RelationTypes.RelationView;
import com.capsule.session.api.ConnectionMessageCounter;
import com.capsule.session.api.SessionClosingHandler;
import com.capsule.session.api.SessionQuery;
import com.capsule.session.api.SessionTypes.SessionClosing;
import com.capsule.session.api.SessionTypes.SessionEventInfo;
import com.capsule.session.api.SessionTypes.SessionInfo;
import com.capsule.user.api.UserQuery;
import com.capsule.user.api.UserTypes.UserProfile;
import com.fasterxml.jackson.annotation.JsonIgnore;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 상태 반응(api.md 19), 메시지(20), 연결 끊기 때 대화 마무리(22, session이 부름).
 * 여기서는 API 규칙(검증·재전송·저장·마감 대체 대사)만 지키고, LLM이 쓰는 글은 ReactionWriter · SceneChatPipeline · ClosingWriter가 맡는다.
 * 메시지의 LLM 호출은 DB 트랜잭션 밖에서 한다: 읽기 → LLM → 저장(한 트랜잭션).
 * 베타는 메이트(에피소드가 있는 캐릭터)만 쓴다: 옛 경로(공통 프롬프트 · 말의 종류 · 점수 · 배경 고르기 · LLM 완료 대사)는 2026-11-30에 지웠다 (ADR 0051)
 */
@Service
public class DialogueService {

    private static final Logger log = LoggerFactory.getLogger(DialogueService.class);

    private static final ExecutorService LLM_THREADS = Executors.newVirtualThreadPerTaskExecutor();

    /** 기억 정리(비동기) 마감 (ADR 0047). 자리 · 사용자별 차례는 MemoryTurns (ADR 0056) */
    private static final Duration MEMORY_BUDGET = Duration.ofSeconds(20);
    /** 세션 카드 머리말 날짜 (예: "11/03 52분") */
    private static final DateTimeFormatter CARD_DATE = DateTimeFormatter.ofPattern("MM/dd");
    /** 고급 모드 1턴 크레딧 (api.md 33 '크레딧 규칙') */
    public static final int ADVANCED_COST = 30;
    /** 보이스 대화 1턴 크레딧 (api.md 33 '크레딧 규칙', 28 '음성') */
    public static final int VOICE_COST = 20;

    private final SessionQuery sessions;
    private final ConnectionMessageCounter messageCounter;
    private final CharacterQuery characters;
    private final ReactionQuery reactions;
    private final RelationQuery relationQuery;
    private final RelationCommands relationCommands;
    private final UserQuery users;
    private final RateLimiter rateLimiter;
    private final ReactionWriter reactionWriter;
    private final FixedLines fixedLines;
    private final SceneChatPipeline chat;
    private final CharacterContents characterContents;
    private final MemoryKeeper memoryKeeper;
    private final ClosingWriter closingWriter;
    private final ConversationRepository conversations;
    private final ConversationRecapRepository recapRepository;
    private final ChatMessageRepository messages;
    private final TransactionTemplate tx;
    private final RuntimeSettings<DialogueProperties> props;
    private final Clock clock;
    private final CreditQuery creditQuery;
    private final CreditCommands creditCommands;
    private final SafetyGuard safety;
    private final VoiceStreams voices;
    private final EpisodeService episodes;
    private final PolicyService policy;
    private final MemoryTurns memoryTurns;
    private final ApplicationEventPublisher publisher;
    private final int basicDailyLimit;
    /** 고급 모드 답장 모델. 비어 있으면 기본 모드와 같은 모델 (api.md 20, 2026-11-23) */
    private final String advancedModel;

    public DialogueService(
            SessionQuery sessions,
            ConnectionMessageCounter messageCounter,
            CharacterQuery characters,
            ReactionQuery reactions,
            RelationQuery relationQuery,
            RelationCommands relationCommands,
            UserQuery users,
            RateLimiter rateLimiter,
            ReactionWriter reactionWriter,
            FixedLines fixedLines,
            SceneChatPipeline chat,
            CharacterContents characterContents,
            MemoryKeeper memoryKeeper,
            ClosingWriter closingWriter,
            ConversationRepository conversations,
            ConversationRecapRepository recapRepository,
            ChatMessageRepository messages,
            PlatformTransactionManager transactionManager,
            RuntimeSettings<DialogueProperties> props,
            Clock clock,
            CreditQuery creditQuery,
            CreditCommands creditCommands,
            SafetyGuard safety,
            VoiceStreams voices,
            EpisodeService episodes,
            PolicyService policy,
            MemoryTurns memoryTurns,
            ApplicationEventPublisher publisher,
            // 기본 모드 하루 상한 (명세 20 '하루 상한', ADR 0056). 0이면 끔
            @Value("${capsule.dialogue.basic-daily-limit:300}") int basicDailyLimit,
            // TODO(judgment): J-16 고급 모드에 쓸 실제 모델 (운영 설정 capsule.llm.advanced-model). 정해지기 전까지 비워 두면 기본 모델
            @Value("${capsule.llm.advanced-model:}") String advancedModel) {
        this.episodes = episodes;
        this.policy = policy;
        this.sessions = sessions;
        this.messageCounter = messageCounter;
        this.characters = characters;
        this.reactions = reactions;
        this.relationQuery = relationQuery;
        this.relationCommands = relationCommands;
        this.users = users;
        this.rateLimiter = rateLimiter;
        this.reactionWriter = reactionWriter;
        this.fixedLines = fixedLines;
        this.chat = chat;
        this.characterContents = characterContents;
        this.memoryKeeper = memoryKeeper;
        this.closingWriter = closingWriter;
        this.conversations = conversations;
        this.recapRepository = recapRepository;
        this.messages = messages;
        this.tx = new TransactionTemplate(transactionManager);
        this.props = props;
        this.clock = clock;
        this.creditQuery = creditQuery;
        this.creditCommands = creditCommands;
        this.safety = safety;
        this.voices = voices;
        this.memoryTurns = memoryTurns;
        this.publisher = publisher;
        this.basicDailyLimit = basicDailyLimit;
        this.advancedModel = advancedModel;
    }

    // --- 19 상태 반응 ---

    public ReactionResponse react(
            long userId, long sessionId, long eventId, UUID requestId, Integer requestedIntensity, Boolean tts) {
        SessionInfo session = openSession(userId, sessionId);
        SessionEventInfo event = sessions.findEvent(sessionId, eventId)
                .orElseThrow(() -> new ApiException(DialogueErrorCode.EVENT_NOT_FOUND));
        long characterId = session.characterId();
        String trigger = triggerOf(event);
        // 강도는 AWAY에만 (없으면 1). 다른 trigger는 보내도 무시
        Integer intensity = trigger.equals("AWAY") ? (requestedIntensity == null ? 1 : requestedIntensity) : null;
        if (intensity != null && (intensity < 1 || intensity > props.current().awayIntensityMax())) {
            throw new ApiException(CommonErrorCode.INVALID_REQUEST);
        }

        // 말투 단계는 친밀도(1~5, I-1 · ADR 0039). 호감도는 상태 변화 전송(18)이 반영하고 그 응답으로 돌려준다
        int stage = relationQuery.stage(userId, characterId);
        // 상태 변화는 LLM이 대사 + 표정 (ADR 0022 결정 18). 에피소드 설정이 없는 캐릭터 · LLM이 마감(llm-budget)을 넘기거나 실패하면
        // 미리 쓴 대사(캐릭터 설정, 순서대로 → 없으면 공통 고정 대사)
        ReactionLine line = null;
        boolean fallback = false;
        PolicyService.ReactionPlan reactionPlan = null;
        // 반응 대사는 대화에 남긴다 (ADR 0047): 대화방이 없으면 만든다 (첫 접속의 말 걸기)
        Conversation conv = conversation(userId, characterId);
        // 재전송 (명세 19): 처음 저장한 줄을 그대로. LLM · 음성을 다시 부르지 않는다 (같은 requestId로 돌리면 음성을 공짜로 계속 받았다)
        Optional<ChatMessage> said =
                messages.findByConversationIdAndRequestIdAndSender(conv.getId(), requestId, CHARACTER);
        if (said.isPresent()) return resentReaction(userId, characterId, requestId, said.get(), tts);
        // 1분 횟수 제한 (명세 19): 반응은 매번 LLM이라 20의 횟수 제한 밖에서 비용이 끝없이 나가지 않게. 재전송은 위에서 세지 않고 돌려줌
        if (!rateLimiter.tryAcquire("rate:reaction:" + userId, REACTIONS_PER_MINUTE, Duration.ofMinutes(1))) {
            throw new ApiException(CommonErrorCode.TOO_MANY_REQUESTS);
        }
        if (reactionWriter.usesLlm(characterId, trigger)) {
            // 상태 변화는 LLM: 관계 단계 + 지난 세션 흐름 + 이번 세션 최근 대화(앞 반응 대사 포함)를 같이 넣는다
            CharacterInfo character = character(characterId);
            String nickname = nickname(userId);
            String summary = recaps(conv.getId());
            // 이번 연결 대화 전부를 넘긴다: 창(reaction-context-lines)은 ReactionWriter가 자른다 (연결 처음부터인지 알아야 해서)
            List<ChatLine> recent =
                    promptLines(userId, messages.findByConversationIdAndSessionIdOrderById(conv.getId(), sessionId));
            LlmContext ctx = LlmContext.app(userId, sessionId, deadline());
            // 정책 (v10): 말 걸기는 '먼저 행동' — 넘겨진 질문 · 장면 소재 · 꺼내 둔 얘기를 사실로 (ADR 0057)
            reactionPlan = policy.reactionPlan(
                    sessionId,
                    characterId,
                    stage,
                    trigger,
                    episodes.forConnection(sessionId, userId, characterId, stage));
            List<String> facts = reactionPlan.facts();
            Optional<ReactionLine> generated = withinBudget(() -> reactionWriter.generate(
                    character, trigger, intensity, stage, nickname, summary, recent, Map.of(), ctx, facts));
            fallback = generated.isEmpty();
            line = generated.orElse(null);
        }
        boolean byLlm = line != null;
        if (line == null) {
            line = characterContents
                    .next(
                            characterId,
                            FixedLines.key(trigger, intensity),
                            trigger,
                            stage,
                            String.valueOf(sessionId),
                            nickname(userId))
                    .orElseGet(() -> fixedLines.reaction(characterId, trigger, intensity, stage, Map.of()));
            // TODO(judgment): J-12 ② LLM이 실패한 대체 대사의 감정. 지금은 없음(동작 없음), 추천은 그 대사 칸의 표정
            if (fallback) line = new ReactionLine(line.content(), null);
        }
        // LLM을 기다리는 사이 연결이 끝났으면 남기지 않는다: 끝난 연결에 반응 줄 · 대화 상태가 다시 생겼다
        if (!sessions.find(sessionId).map(SessionInfo::inProgress).orElse(false)) {
            throw new ApiException(DialogueErrorCode.CONNECTION_ENDED);
        }
        boolean first = saveReaction(
                conv.getId(),
                sessionId,
                requestId,
                FixedLines.key(trigger, intensity),
                fixedLines.situation(characterId, trigger, intensity, Map.of()),
                line);
        // 같은 requestId가 동시에 와서 다른 요청이 먼저 저장했다: 그쪽 줄로 재전송처럼 답한다 (음성을 두 번 만들지 않게.
        // 크레딧은 requestId당 한 번이라 두 번째 음성은 공짜였다)
        if (!first) {
            return messages.findByConversationIdAndRequestIdAndSender(conv.getId(), requestId, CHARACTER)
                    .map(m -> resentReaction(userId, characterId, requestId, m, tts))
                    .orElseThrow();
        }
        // 대화 상태 (v10): 먼저 건 말이 질문이면 답 기다림, 말 걸기에 꺼낸 소재는 쓴 것으로
        try {
            policy.commitReaction(
                    sessionId,
                    // 고정 대사로 떨어졌으면(fallback) 계획의 소재는 안 나간 것: 상태만 다시 읽어 적는다
                    reactionPlan != null && !fallback
                            ? reactionPlan
                            : policy.reactionPlan(sessionId, characterId, stage, "-", null),
                    trigger,
                    line.content());
        } catch (RuntimeException e) {
            log.warn("대화 상태 저장 실패 (반응): {}", e.toString());
        }
        publisher.publishEvent(new MateSpoke(
                userId,
                sessionId,
                characterId,
                trigger,
                intensity,
                byLlm,
                PipelineVersion.CURRENT,
                Instant.now(clock))); // 운영 신호 (ADR 0056)
        // 명세 19: 모션·표정은 대사의 감정으로 고른다 (trigger 기준 '알아채는' 동작은 18이 줌)
        // TODO(judgment): J-04 ④ 강도를 동작에도 쓸지. 지금은 대사(고정 대사 칸 · LLM 입력)에만
        // 감정 후보는 캐릭터 표정 목록(character_profiles.expressions): 답의 표정 줄, 없거나 목록 밖이면 null (ADR 0044)
        Reaction reaction = emotionReaction(characterId, line.emotion());
        ReactionVoice voice = reactionVoice(userId, characterId, requestId, line, tts);
        // 뼈대는 세션당 캐릭터 1명
        return new ReactionResponse(
                requestId,
                List.of(new ReactionCharacter(
                        characterId,
                        line.content(),
                        line.narration(),
                        line.emotion(),
                        reaction.motion(),
                        reaction.expression(),
                        fallback,
                        voice.audio())),
                voice.charged(),
                voice.credits());
    }

    /**
     * 19 반응 대사를 대화에 남긴다 (ADR 0047): 다음 답장 · 반응 · 흐름 카드가 메이트가 방금 한 말을 안다 (32 목록에는 안 나감).
     * 숨긴 칸은 그때 일어난 일(상황 줄, 프롬프트에서 사용자 차례가 됨) + 답장과 같은 모양(표정 · 지문 줄).
     * 같은 requestId가 다시 오면(재전송) 처음 것을 둔다
     *
     * @return 이 요청이 처음 저장했으면 true. false면 같은 requestId가 동시에 와서 다른 요청이 먼저 저장했다
     */
    private boolean saveReaction(
            long conversationId, long sessionId, UUID requestId, String reaction, String situation, ReactionLine line) {
        List<String> aside = new ArrayList<>();
        aside.add(MateScene.SITUATION + situation.replace("\n", " "));
        if (line.emotion() != null) aside.add("표정: " + line.emotion());
        if (line.narration() != null) aside.add("지문: " + line.narration());
        try {
            tx.execute(s -> messages.save(ChatMessage.reaction(
                    conversationId,
                    sessionId,
                    requestId,
                    reaction,
                    line.content(),
                    String.join("\n", aside),
                    Instant.now(clock))));
            return true;
        } catch (DataIntegrityViolationException e) {
            log.debug("반응 대사 재전송(requestId {}): 처음 저장한 것을 둠", requestId);
            return false;
        }
    }

    /** 19 요청 제한: 상태 이벤트(18)마다 한 번이라 평소엔 1분에 몇 번 */
    private static final int REACTIONS_PER_MINUTE = 10;

    /**
     * 19 재전송: 20 재전송처럼 대사 · 지문만 (감정 · 동작 · 표정 · 음성은 다시 주지 않음), charged는 처음 깎은 값.
     * credits는 처음 응답처럼 tts를 보냈을 때만 (명세 19 응답 표)
     */
    private ReactionResponse resentReaction(
            long userId, long characterId, UUID requestId, ChatMessage said, Boolean tts) {
        int charged = creditQuery.spentFor(userId, requestId);
        return new ReactionResponse(
                requestId,
                List.of(new ReactionCharacter(
                        characterId,
                        said.getContent(),
                        MateScene.narration(said.getAside()),
                        null,
                        null,
                        null,
                        false,
                        null)),
                charged,
                Boolean.TRUE.equals(tts) ? tx.execute(s -> creditQuery.current(userId)) : null);
    }

    private record ReactionVoice(String audio, int charged, Credits credits) {}

    /**
     * 19 '음성' (2026-11-25, 말 걸기 목소리): tts + 설정 voiceEnabled + 크레딧 20이면 대사 전체를 mp3 하나로.
     * 음성을 만들었을 때만 깎는다(보이스 20, 같은 requestId는 한 번). 아니면 글만 (에러 아님, 28과 같은 규칙)
     */
    private ReactionVoice reactionVoice(long userId, long characterId, UUID requestId, ReactionLine line, Boolean tts) {
        if (!Boolean.TRUE.equals(tts)) return new ReactionVoice(null, 0, null);
        Credits now = creditQuery.current(userId);
        if (!voices.enabled(userId) || now.todayRemaining() < VOICE_COST) return new ReactionVoice(null, 0, now);
        byte[] mp3;
        try {
            mp3 = voices.speakOnce(
                            userId,
                            characterId,
                            line.content(),
                            voiceTags(characterId).pick(line.voice()))
                    .orElse(null);
        } catch (RuntimeException e) {
            log.warn("반응 음성 만들기 실패 (사용자 {}, 캐릭터 {}): {}", userId, characterId, e.toString());
            mp3 = null;
        }
        if (mp3 == null) return new ReactionVoice(null, 0, now);
        SpendResult spent = creditCommands.spend(
                userId,
                VOICE_COST,
                spendTitle(false, true, character(characterId).name()),
                requestId);
        // 음성을 만든 사이 잔액이 모자라짐: 깎지 않고 음성도 주지 않는다
        if (!spent.spent()) return new ReactionVoice(null, 0, spent.credits());
        return new ReactionVoice(Base64.getEncoder().encodeToString(mp3), VOICE_COST, spent.credits());
    }

    // --- 20 메시지 ---

    public MessageResponse send(long userId, long sessionId, MessageRequest request) {
        return reply(accept(userId, sessionId, request), null);
    }

    /**
     * 받아 둔 메시지 (명세 20 · 28): 검증 · 재전송 확인 · 사용자 말 저장 · 속도 제한까지 끝난 상태.
     * answered가 있으면 이미 답한 재전송, inFlightSince가 있으면 같은 requestId가 처리 중.
     * voice는 이번 턴에 음성을 보낼지 (28만, {@link #withVoice}). credits는 accept가 잔액을 읽었으면 그 값 (고급 모드), 아니면 null
     */
    public record Accepted(
            SessionInfo session,
            Conversation conversation,
            MessageRequest request,
            MessageResponse answered,
            Instant inFlightSince,
            boolean voice,
            Credits credits) {

        public Accepted(
                SessionInfo session,
                Conversation conversation,
                MessageRequest request,
                MessageResponse answered,
                Instant inFlightSince) {
            this(session, conversation, request, answered, inFlightSince, false, null);
        }

        /** 새로 답할 요청인지 (재전송 · 처리 중 대기가 아님) */
        public boolean fresh() {
            return answered == null && inFlightSince == null;
        }
    }

    /**
     * 28 음성 (명세 28 '음성', ADR 0034): tts 요청 + 설정 voiceEnabled + 크레딧(보이스 20, 고급이면 50)이면 음성을 켠다.
     * 아니면 그대로(음성 없이 글만, 에러 아님). 재전송 · 처리 중 대기는 음성을 보내지 않는다
     */
    public Accepted withVoice(Accepted a) {
        if (!a.fresh() || !Boolean.TRUE.equals(a.request().tts())) return a;
        long userId = a.session().userId();
        if (!voices.enabled(userId)) return a;
        int cost = VOICE_COST + (a.request().modeOrBasic() == ChatMode.ADVANCED ? ADVANCED_COST : 0);
        // 고급 모드는 accept가 방금 읽은 잔액을 다시 쓴다 (같은 요청 안에서 두 번 읽지 않는다)
        Credits credits;
        try {
            credits = a.credits() != null ? a.credits() : tx.execute(s -> creditQuery.current(userId));
        } catch (RuntimeException e) {
            // 잔액을 못 읽으면 이번 턴은 글만 (안 깎음). 받아 둔 사용자 말이 답 없이 남지 않게 예외를 올리지 않는다
            log.warn("보이스 잔액 조회 실패, 이번 턴은 글만: {}", e.toString());
            return a;
        }
        if (credits.todayRemaining() < cost) return a;
        return new Accepted(a.session(), a.conversation(), a.request(), null, null, true, credits);
    }

    /** 이 턴의 음성 스트림 (withVoice가 켠 요청만). 받은 음성 조각을 sink로 (false를 돌려주면 음성을 멈춤) */
    public VoiceStream voiceStream(Accepted a, java.util.function.Predicate<VoiceStream.AudioChunk> sink) {
        long mateId = a.session().characterId();
        // 조각마다 문장 표정 (명세 28 audio expression). 한 답 안에서 같은 감정은 같은 표정 파일로
        Map<String, ExpressionRef> faces = new java.util.concurrent.ConcurrentHashMap<>();
        return voices.open(a.session().userId(), mateId, voiceTags(mateId), sink)
                .faces(e -> faces.computeIfAbsent(e, k -> faceOf(mateId, k)));
    }

    /** 메이트의 목소리 태그 (ADR 0045). 설정이 없으면 빈 값 (태그 없이 읽음) */
    private CharacterContent.Voice voiceTags(long characterId) {
        return characterContents.find(characterId).map(CharacterContent::voice).orElse(CharacterContent.Voice.NONE);
    }

    public Duration voiceWait() {
        return voices.waitAfterDone();
    }

    /** 20 · 28 앞부분. 여기서 나는 오류는 보통 HTTP 오류다 (28은 스트림을 열기 전) */
    public Accepted accept(long userId, long sessionId, MessageRequest request) {
        SessionInfo session = openSession(userId, sessionId);
        if (request.characterId() != session.characterId()) {
            throw new ApiException(DialogueErrorCode.CHARACTER_NOT_IN_SESSION);
        }
        Conversation conversation = conversation(userId, session.characterId());

        // 재전송은 한도 검사 전에 돌려준다: 응답을 못 받아 다시 보낸 요청이 429가 되면 안 됨
        Optional<MessageResponse> answered = answered(conversation, session, request);
        if (answered.isPresent()) {
            return new Accepted(session, conversation, request, answered.get(), null);
        }
        Optional<ChatMessage> asked = question(conversation, request);
        if (asked.isPresent()) {
            return new Accepted(
                    session, conversation, request, null, asked.get().getCreatedAt());
        }
        // 안전 위반 반복이면 정지 중 (명세 20 '안전'). 재전송(이미 답함 · 처리 중)은 위에서 그대로 돌려준다
        Optional<Instant> suspended = safety.suspendedUntil(userId);
        if (suspended.isPresent()) {
            throw new ApiException(DialogueErrorCode.CHAT_SUSPENDED, Map.of("until", suspended.get()));
        }
        // 고급 모드는 LLM 전에 잔액을 본다 (명세 20 '대화 모드 · 크레딧'). 모자라면 아무것도 저장하지 않고 409.
        // 크레딧 조회는 지난 출석분 소멸을 쓰므로 쓰기 트랜잭션 안에서 (CreditQuery.current)
        Credits credits = null;
        if (request.modeOrBasic() == ChatMode.ADVANCED) {
            credits = tx.execute(s -> creditQuery.current(userId));
            if (credits.todayRemaining() < ADVANCED_COST) {
                throw new ApiException(DialogueErrorCode.CREDIT_INSUFFICIENT, Map.of("credits", credits));
            }
        }
        // 한도 검사보다 먼저 저장한다: 같은 requestId가 동시에 오면 늦은 쪽은 UNIQUE에 막혀 먼저 온 쪽의 답장을 기다린다.
        // 그래서 처리 중 재전송은 횟수에 세지 않는다(명세 20). 저장은 바로 커밋되므로 429면 이 사용자 말을 지운다
        try {
            messages.saveAndFlush(ChatMessage.question(
                    conversation.getId(),
                    sessionId,
                    request.requestId(),
                    request.content(),
                    request.inputType().name(),
                    Instant.now(clock)));
        } catch (DataIntegrityViolationException e) {
            // 다른 쪽이 먼저 저장했으면 그 답을 기다린다. 다른 이유의 무결성 오류면 그대로 던진다
            ChatMessage other = question(conversation, request).orElseThrow(() -> e);
            return new Accepted(session, conversation, request, null, other.getCreatedAt());
        }
        try {
            limits(userId, request);
        } catch (RuntimeException e) {
            // 한도에 걸렸거나 한도 검사가 실패(Redis 오류)하면 저장한 사용자 말을 지운다: 남으면 같은 requestId 재전송이
            // 처리 중으로 보여 35초를 기다리고, 새 요청에는 답 없는 말로 남는다
            messages.deleteQuestion(conversation.getId(), request.requestId());
            throw e;
        }
        return new Accepted(session, conversation, request, null, null, false, credits);
    }

    /** 1분 횟수 제한과 기본 모드 하루 상한 (명세 20). 넘으면 ApiException */
    private void limits(long userId, MessageRequest request) {
        if (!rateLimiter.tryAcquire(
                "rate:chat:" + userId,
                props.current().messageLimit(),
                props.current().messageLimitWindow())) {
            throw new ApiException(CommonErrorCode.TOO_MANY_REQUESTS);
        }
        // 기본 모드 하루 상한 (명세 20 '하루 상한', ADR 0056): 크레딧 0인 대화로 비용이 끝없이 나가지 않게. 고급 모드는 크레딧이 막는다
        if (basicDailyLimit > 0 && request.modeOrBasic() == ChatMode.BASIC) {
            java.time.LocalDate today = java.time.LocalDate.now(clock.withZone(ClockConfig.KST));
            if (!rateLimiter.tryAcquire("rate:chat-day:" + userId + ":" + today, basicDailyLimit, Duration.ofDays(1))) {
                publisher.publishEvent(new ChatLimitReached(userId, basicDailyLimit, Instant.now(clock)));
                throw new ApiException(
                        DialogueErrorCode.DAILY_CHAT_LIMIT,
                        Map.of(
                                "resetAt",
                                today.plusDays(1).atStartOfDay(ClockConfig.KST).toInstant()));
            }
        }
    }

    /**
     * 20 · 28 뒷부분: 답장을 만들어 저장한다.
     *
     * @param onReply null이 아니면 스트리밍(명세 28): 지금까지의 대사 · 지문을 넘긴다. 재전송 · 처리 중 대기는 부르지 않는다
     */
    public MessageResponse reply(Accepted a, Consumer<Partial> onReply) {
        if (a.answered() != null) return a.answered();
        if (a.inFlightSince() != null)
            return awaitAnswer(a.session(), a.conversation(), a.request(), a.inFlightSince());
        try {
            return answer(a.session(), a.conversation(), a.request(), onReply, a.voice());
        } catch (ApiException e) {
            throw e; // 끝난 연결 · 크레딧 부족: answer가 이미 정리했다
        } catch (RuntimeException e) {
            // 예상 못 한 실패(DB · 저장 오류): 답장이 저장되지 않았으면 사용자 말도 지운다. 같은 requestId로 다시 보내면 새로 답한다
            if (answered(a.conversation(), a.session(), a.request()).isEmpty())
                messages.deleteQuestion(a.conversation().getId(), a.request().requestId());
            throw e;
        }
    }

    /**
     * 읽기 → LLM(트랜잭션 밖, llm-budget) → 저장(한 트랜잭션: 호감도 · 답장).
     * 저장 트랜잭션은 연결의 대화 수(countReply)부터 올린다 (2026-11-23): 연결 행을 잠그고, 연결 끊기(22)도 연결 행을 먼저 잠근 채
     * 커밋까지 간다. 그래서 종료와 겹치면 여기서 종료가 끝나길 기다린 뒤 끝난 연결이라 0행 → 아무것도 남기지 않는다.
     * 종료보다 먼저 잡으면 이 답장까지 커밋된 뒤에 종료가 정산·요약한다. 잠금 순서가 종료(연결 → relation → 대화)와 같아 교착이 없다
     * (호감도 applyChat이 relation 행을 잠그므로 반드시 그 앞에서). 크레딧(사용자 잠금)은 트랜잭션 맨 끝에 잡는다 (2026-11-23).
     * 안전 위반이면 LLM을 부르지 않고 거절 대사 · 0점 · 위반 기록 (명세 20 '안전')
     */
    private MessageResponse answer(
            SessionInfo session,
            Conversation conversation,
            MessageRequest request,
            Consumer<Partial> onReply,
            boolean voice) {
        long userId = session.userId();
        long sessionId = session.id();
        long characterId = session.characterId();
        UUID requestId = request.requestId();
        long startedNanos = System.nanoTime(); // 운영 신호 latency_ms

        List<ChatMessage> earlier =
                messages.findByConversationIdAndSessionIdOrderById(conversation.getId(), sessionId).stream()
                        .filter(m -> !m.getRequestId().equals(requestId))
                        .toList();
        // 신고로 가린 답장(41) · 안전 위반 턴은 이전 대화에서도 뺀다
        List<ChatLine> history = promptLines(userId, earlier);
        CharacterInfo character = character(characterId);
        ChatMode mode = request.modeOrBasic();
        // 말투 · 장면 단계는 친밀도(1~5, 함께한 시간). 옛 호감도 단계는 쓰지 않는다 (I-1, ADR 0039)
        int stage = relationQuery.stage(userId, characterId);
        List<ChatInput.Note> notes = memoryKeeper.notes(userId, characterId); // 기억은 한 번만 읽는다 (facts는 같은 행)
        String episode = episodes.forConnection(sessionId, userId, characterId, stage); // 연결마다 고정 (다음 접속에서 바뀜)
        // 안전 (명세 20 '안전'): LLM에 넘기기 전에 판정. 위반이면 LLM을 부르지 않고 정해진 거절 대사
        Optional<String> violation = safety.violation(request.content());
        LlmContext ctx = LlmContext.app(userId, sessionId, deadline())
                .withChatModel(mode == ChatMode.ADVANCED ? advancedModel : null);
        // 정책 (v10, ADR 0057): 답장 앞에 코드 · 결정 모델이 이번 행동과 카드에 넣을 사실 줄을 정한다. 위반 턴은 건너뛴다
        PolicyService.TurnPlan plan = violation.isPresent()
                ? null
                : policy.plan(sessionId, characterId, stage, history, request.content(), episode, ctx);
        ChatInput input = new ChatInput(
                character,
                nickname(userId),
                stage,
                recaps(conversation.getId()),
                history,
                request.content(),
                Map.of(),
                notes,
                episode,
                plan == null ? null : plan.policy());
        // 에피소드 설정이 없는 캐릭터는 파이프라인이 예외를 던져 LLM 없이 대체 대사 (ADR 0051)
        Optional<ChatOutcome> outcome = violation.isPresent()
                ? Optional.empty()
                : onReply == null ? withinBudget(() -> chat.reply(input, ctx)) : streamed(input, ctx, onReply);
        String reply = violation.isPresent()
                ? safety.refusalLine()
                : outcome.map(ChatOutcome::reply)
                        .orElseGet(() -> characterContents
                                .next(
                                        characterId,
                                        "REPLY_FALLBACK",
                                        null,
                                        input.stage(),
                                        String.valueOf(sessionId),
                                        input.nickname())
                                .map(ReactionLine::content)
                                .orElseGet(() -> fixedLines.replyFallback(characterId)));
        // 메이트 답의 숨긴 칸(표정 · 지문, ADR 0039). 지문은 화면에도 보인다 (명세 20 narration)
        // 대체 대사는 숨긴 칸에 표시한다: 지난 만남 카드 · 기억이 "채린이 '놓쳤다'고 되풀이했다"처럼 적지 않게 (12/1 배포 사고 뒤)
        String aside = outcome.filter(o -> o.trace() != null)
                .map(o -> (String) o.trace().get(SceneChatPipeline.ASIDE))
                .orElse(violation.isPresent() ? null : MateScene.FALLBACK);
        MessageResponse response;
        Credits[] shortOf = {null}; // 답하는 사이 크레딧이 모자라짐 → 409 (아래)
        try {
            response = tx.execute(status -> {
                // 진행 중이면 연결의 대화 수 +1 (명세 22 messageCount, 2026-11-23). 끝났으면 0행.
                // 연결 행 잠금이 relation 잠금(applyChat)보다 먼저여야 종료와 잠금 순서가 같다 (위 Javadoc)
                if (!messageCounter.countReply(sessionId)) {
                    status.setRollbackOnly(); // 답하는 사이 연결이 끝났다: 정산·요약이 끝난 세션에 남기지 않는다
                    return null;
                }
                // 호감도 (ADR 0058): 정책 읽기가 고른 상대 태도의 점수. 대체 대사 · 위반 · 읽기 실패 턴은 0.
                // 0점이어도 부른다: 그날 대화 턴 +1(친밀도) · 잠금 순서
                ChatScore score = plan != null && outcome.isPresent() ? plan.score() : ChatScore.none();
                AffinityChange affinity =
                        relationCommands.applyChatScore(userId, characterId, sessionId, requestId, score);
                ChatMessage saved = messages.save(ChatMessage.reply(
                                conversation.getId(), sessionId, requestId, reply, mode.name(), Instant.now(clock))
                        .withAside(aside));
                violation.ifPresent(category -> safety.record(userId, sessionId, requestId, category));
                // 크레딧은 맨 끝에 (사용자 잠금, 연결 → relation → 대화 → credit 순서라 종료와 교착이 없다).
                // 고급 모드 · 보이스는 LLM 답장이 성공했을 때만 깎는다 (fallback · 안전 경고 턴은 안 깎음, 같은 requestId는 한 번만).
                // 둘 다면 한 줄로 50 (명세 33 '크레딧 규칙', 28 '음성')
                boolean llmReply = outcome.isPresent();
                boolean advanced = mode == ChatMode.ADVANCED;
                int charged = 0;
                Credits credits = null;
                if (llmReply && (advanced || voice)) {
                    boolean voicePart = voice; // 이번에 보이스 몫까지 깎는지
                    int cost = (advanced ? ADVANCED_COST : 0) + (voicePart ? VOICE_COST : 0);
                    SpendResult spent = creditCommands.spend(
                            userId, cost, spendTitle(advanced, voicePart, character.name()), requestId);
                    if (!spent.spent() && advanced && voicePart) {
                        // 음성을 켠 뒤 잔액이 모자라짐: 고급 모드 몫만이라도 (음성은 이미 나가는 중이라 그대로 둠)
                        voicePart = false;
                        cost = ADVANCED_COST;
                        spent = creditCommands.spend(
                                userId, cost, spendTitle(true, false, character.name()), requestId);
                    }
                    if (spent.spent()) {
                        charged = cost;
                        // 재전송 charged를 처음과 같게: 보이스 몫까지 깎였는지 남긴다
                        if (voicePart) saved.markVoiceCharged();
                    } else if (advanced) {
                        // 잔액을 확인한 뒤 다른 요청이 먼저 써서 모자라졌다: 409로 되돌린다 (아무것도 남기지 않음, 명세 20).
                        // 그래서 저장된 고급 모드 LLM 답장은 늘 깎인 것이다 (재전송 charged의 근거)
                        shortOf[0] = spent.credits();
                        status.setRollbackOnly();
                        return null;
                    }
                    // 보이스만 모자라짐: 깎지 않는다 (그 기능만 멈춤, 음성은 이미 나가는 중)
                    credits = spent.credits();
                } else if (advanced || voice) {
                    credits = creditQuery.current(userId);
                }
                String emotion = outcome.map(ChatOutcome::emotion).orElse(null);
                Reaction reaction = emotionReaction(characterId, emotion);
                MessageResponse answered = new MessageResponse(
                        requestId,
                        characterId,
                        userMessageId(conversation, requestId),
                        saved.getId(),
                        reply,
                        MateScene.narration(aside),
                        emotion,
                        reaction.motion(),
                        reaction.expression(),
                        responseLines(characterId, outcome, reply, reaction),
                        affinity,
                        violation.isEmpty() && outcome.isEmpty(),
                        null, // audioBase64: 답장 음성은 28 스트리밍 audio 이벤트로만 (명세 28 '음성')
                        mode,
                        charged,
                        credits,
                        violation.isPresent() ? MessageResponse.SAFETY_WARNING : null,
                        null, // background: 연결 시작(16)에서 정한 장면 배경 그대로, 답장으로 바꾸지 않는다 (명세 20 '배경', ADR 0041 · 0051)
                        voice);
                // 운영 신호 (ADR 0056): 답장 저장 트랜잭션 안이라 롤백(연결 끝남 · 크레딧 모자람)되면 남지 않음
                publisher.publishEvent(new MessageAnswered(
                        userId,
                        sessionId,
                        characterId,
                        mode.name(),
                        request.inputType() == null ? null : request.inputType().toString(),
                        voice,
                        answered.fallback(),
                        violation.isPresent(),
                        charged,
                        PipelineVersion.CURRENT,
                        reply.length(),
                        answered.lines().size(),
                        (System.nanoTime() - startedNanos) / 1_000_000,
                        Instant.now(clock)));
                return answered;
            });
        } catch (DataIntegrityViolationException e) {
            // 기다리다 이어받은 요청과 먼저 온 요청이 둘 다 답했다: 먼저 저장된 답장으로
            return answered(conversation, session, request).orElseThrow(() -> e);
        }
        if (response == null) {
            // 답을 못 받은 사용자 말은 지운다 (대화방 기록에 남지 않게). 종료 카드에 이미 들어갔으면 카드에만 남는다
            messages.deleteQuestion(conversation.getId(), requestId);
            if (shortOf[0] != null) {
                throw new ApiException(DialogueErrorCode.CREDIT_INSUFFICIENT, Map.of("credits", shortOf[0]));
            }
            throw new ApiException(DialogueErrorCode.CONNECTION_ENDED);
        }
        // 대화 상태 (v10): 나간 말로 상태를 적는다 (질문이면 답 기다림, 행동 · 소재 · 턴 수)
        if (plan != null) {
            try {
                policy.commit(sessionId, plan, reply, outcome.isPresent()); // 대체 대사 턴은 태도를 안 적는다 (0점이었으니)
            } catch (RuntimeException e) {
                log.warn("대화 상태 저장 실패 (다음 턴은 지난 상태로): {}", e.toString());
            }
        }
        // 기억 ①: 답장을 저장한 뒤 이번 사용자 말에서 기억할 것을 정리한다 (답장을 늦추지 않게 따로).
        // 마감 20초 · 동시에 8개까지 · 같은 사용자는 차례로 (ADR 0047): 공급자가 느릴 때 턴마다 3분짜리 스레드가 쌓였고,
        // 같은 사용자의 연속 턴이 같이 돌면 둘 다 같은 사실을 ADD 했다. 자리가 없으면 이번 턴은 기억하지 않을 뿐이다
        // 자리 · 차례는 MemoryTurns (ADR 0056: 자리가 없으면 기다렸다가, 그래도 없으면 신호. 차례는 Redis라 서버가 여러 대여도)
        Runnable remember = () -> memoryTurns.run(
                userId,
                () -> memoryKeeper.afterTurn(
                        character,
                        userId,
                        requestId,
                        request.content(),
                        PromptVars.tail(history, props.current().signalContextLines()),
                        LlmContext.app(userId, sessionId, Instant.now(clock).plus(MEMORY_BUDGET))));
        if (!props.current().memoryEnabled() || violation.isPresent()) return response; // 위반한 말은 기억하지 않는다
        // "ㅇㅇ" · "ㅋㅋ"처럼 자음 · 말줄임뿐인 말에는 기억할 게 없어 기억 정리(LLM 1~3번)를 부르지 않는다.
        // 대체 대사 턴은 돌린다: 사용자 말의 사실은 답장 LLM이 실패한 것과 상관없다. 심심하다는 말도 돌린다("심심해서 기타 배워")
        if (MateScene.reactionOnly(request.content())) return response;
        if (props.current().memoryAsync()) LLM_THREADS.execute(remember);
        else remember.run();
        return response;
    }

    /**
     * 같은 requestId가 아직 처리 중: 끝날 때까지 기다렸다가 같은 답장 (명세 20).
     * 먼저 온 요청이 사용자 말을 저장한 지 in-flight-wait가 지나도 답이 없으면(중간에 죽음) 이 요청이 이어서 답한다.
     */
    private MessageResponse awaitAnswer(
            SessionInfo session, Conversation conversation, MessageRequest request, Instant askedAt) {
        Instant deadline = askedAt.plus(props.current().inFlightWait());
        while (Instant.now(clock).isBefore(deadline)) {
            Optional<MessageResponse> answered = answered(conversation, session, request);
            if (answered.isPresent()) {
                return answered.get();
            }
            try {
                Thread.sleep(props.current().inFlightPoll());
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException(e);
            }
        }
        return answer(session, conversation, request, null, false); // 이어받은 요청은 음성 없이 (처리 중 대기와 같음)
    }

    /**
     * 명세 28: 답장을 스트리밍으로 만들며 대사를 흘려 보낸다.
     * 첫 대사를 llm-budget 안에 못 보내면 대체 대사(20과 같은 시간). 첫 대사를 보낸 뒤에는 끝까지 기다린다:
     * 이미 보인 글을 대체 대사로 바꾸지 않으려고. 끝까지의 상한은 LLM http-timeout이다
     */
    /**
     * 명세 28 reply 이벤트: 지금까지의 대사(아직 없으면 "")와 지문(메이트 답만, 없으면 null). 구조화 출력(ADR 0050)이라 대사가 먼저 오고 지문은 뒤에 채워진다.
     * voice는 답의 '목소리:' 줄(ADR 0045): 음성 태그에만 쓰고 화면에는 안 보낸다
     */
    public record Partial(
            String content,
            String narration,
            @JsonIgnore String voice,
            @JsonIgnore List<ChatOutcome.Line> lines) {

        public Partial(String content, String narration) {
            this(content, narration, null, List.of());
        }
    }

    private Optional<ChatOutcome> streamed(ChatInput input, LlmContext ctx, Consumer<Partial> onReply) {
        // 0 = 첫 대사 전, 1 = 흘려 보내는 중, 2 = 대체 대사로 넘어감 (넘어간 뒤 온 글은 보내지 않는다)
        AtomicInteger state = new AtomicInteger();
        Partial[] last = {null};
        // 후보 둘 (v10, ADR 0057): a가 다 오기 전엔 화면 · 음성에 안 보낸다 (a가 검사에 걸리면 b로 바꾸는데, 나간 글은 못 바꾼다).
        // a가 탈락이 아니면 그때부터 흘리고(조기 확정: 파이프라인은 shown이면 a로 간다), 탈락이면 끝까지 기다려 고른 답만 최종으로 보낸다.
        // 벌점(말끝 · 말버릇)으로는 기다리지 않는다: 12/1 배포 직후 벌점 0.5로 붙잡으니 화면이 빈 채 7초 마감에 걸려 거의 매 턴 대체 대사가 나갔다.
        // 벌점 선택은 20(비스트리밍)과 품질 측정에서만 — 스트리밍은 첫 글자가 먼저다
        boolean two = props.current().replyCandidates();
        boolean[] held = {false};
        boolean[] received = {false}; // 토큰이 하나라도 왔으면 LLM은 살아 있다: 마감이 지나도 대체 대사로 바꾸지 않고 기다린다
        // 화면에 나간 게 있는지(대사 · 지문)를 게이트웨이에 알린다: 나간 뒤 실패하면 다시 부르지 않고, 숨긴 칸만 온 때는 대체 공급자로
        Llm.TextSink onText = new Llm.TextSink() {
            @Override
            public void accept(String raw) {
                if (raw != null && !raw.isBlank()) received[0] = true;
                if (two && last[0] == null) {
                    if (held[0] || !ReplyStream.firstDone(raw)) return;
                    List<ChatOutcome.Line> a = ReplyStream.lines(raw);
                    DialoguePolicy.Check c = SceneChatPipeline.check(input, a == null ? "" : ChatOutcome.joined(a));
                    if (c.drop()) { // 되묻기 · 큰 겹침 · 존댓말만
                        held[0] = true; // b를 기다린다: 최종 답(20과 같은 길)만 나간다
                        return;
                    }
                }
                List<ChatOutcome.Line> lines = ReplyStream.lines(raw);
                Partial part = new Partial(
                        lines == null ? "" : ChatOutcome.joined(lines),
                        MateScene.narration(raw),
                        MateScene.voiceLine(raw),
                        lines == null ? List.of() : lines);
                if ((part.content().isBlank() && part.narration() == null) || part.equals(last[0])) return;
                if (state.compareAndSet(0, 1) || state.get() == 1) {
                    last[0] = part;
                    try {
                        onReply.accept(part);
                    } catch (RuntimeException e) {
                        // 화면 쓰기 실패를 LLM 실패로 바꾸지 않는다 (게이트웨이가 다른 공급자로 다시 부르면 비용 두 번)
                        // 화면 쓰기는 예외를 던지지 않으니 여기 걸리는 건 음성 자르기 쪽 버그다: 조각이 빠질 수 있어 남긴다
                        log.warn("스트림 대사 · 음성 넘기기 실패: {}", e.toString());
                    }
                }
            }

            @Override
            public boolean shown() {
                return last[0] != null;
            }
        };
        CompletableFuture<ChatOutcome> call =
                CompletableFuture.supplyAsync(() -> chat.reply(input, ctx, onText), LLM_THREADS);
        try {
            return Optional.ofNullable(call.get(props.current().llmBudget().toMillis(), TimeUnit.MILLISECONDS));
        } catch (TimeoutException e) {
            // 토큰이 흐르고 있으면(a가 아직 다 안 왔거나, a가 탈락해 b를 기다리는 중) LLM은 살아 있다: 대체 대사보다 몇 초 더
            // 기다리는 게 낫다. 대체 대사는 마감까지 글자가 하나도 안 온 때만 (공급자가 응답을 시작도 못 한 때)
            if (held[0] || received[0]) return await(call);
            if (state.compareAndSet(0, 2)) {
                // 기다리기만 멈춘다: 진행 중인 LLM 호출은 끝까지 돌고 기록된다(20과 같음). 그 뒤 온 글은 state 2라 안 보낸다
                log.warn("스트리밍 답장의 첫 대사가 {} 안에 안 옴, 고정 대사로 대체", props.current().llmBudget());
                return Optional.empty();
            }
            return await(call);
        } catch (ExecutionException e) {
            log.warn("LLM 호출 실패, 고정 대사로 대체", e.getCause());
            return Optional.empty();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return Optional.empty();
        }
    }

    /** 명세 19·20: 감정 이름으로 반응 표에서 모션·표정을 고른다. 감정이 없거나 그 감정 행이 없으면 동작 없음 */
    // TODO(judgment): J-07 ②·J-12 ② 감정이 없을 때(LLM 마감 초과 등) 기본 감정을 쓸지. 지금은 동작 없음
    private Reaction emotionReaction(long characterId, String emotion) {
        if (emotion == null) return Reaction.NONE;
        return reactions.pick(characterId, emotion, null);
    }

    /** 감정 이름 → 표정 파일 (28 audio 조각의 표정). 없으면 null */
    private ExpressionRef faceOf(long characterId, String emotion) {
        return emotionReaction(characterId, emotion).expression();
    }

    /** 명세 20 lines: 문장마다 표정. 첫 문장은 위 expression과 같은 것. LLM 답이 아니면(대체 · 거절 대사) 한 줄에 표정 null */
    private List<MessageResponse.Line> responseLines(
            long characterId, Optional<ChatOutcome> outcome, String reply, Reaction first) {
        if (outcome.isEmpty()) return List.of(new MessageResponse.Line(reply, null, null));
        List<ChatOutcome.Line> lines = outcome.get().lines();
        // 한 답 안에서 같은 감정은 같은 표정 파일로 (반응 표가 감정마다 여러 행이면 고르기가 무작위라)
        Map<String, ExpressionRef> faces = new java.util.HashMap<>();
        if (!lines.isEmpty() && lines.get(0).emotion() != null)
            faces.put(lines.get(0).emotion(), first.expression());
        List<MessageResponse.Line> out = new ArrayList<>();
        for (ChatOutcome.Line l : lines) {
            ExpressionRef face =
                    l.emotion() == null ? null : faces.computeIfAbsent(l.emotion(), e -> faceOf(characterId, e));
            out.add(new MessageResponse.Line(l.content(), l.emotion(), face));
        }
        return out;
    }

    /**
     * 이미 답한 requestId면 저장된 답장. mode는 저장된 답장의 모드(요청 값이 아니라), safety는 위반 기록으로,
     * charged는 처음 답할 때와 같게: 이 requestId로 실제로 깎인 크레딧(원장). 옛 추정(사용자 말에 종류가 남음 = LLM 답장)은
     * 종류를 고르지 않는 메이트에서 늘 0이었다 (2026-11-30). credits는 고급 모드 · 음성이면 지금 크레딧 (재전송은 다시 깎지 않는다)
     */
    private Optional<MessageResponse> answered(Conversation conversation, SessionInfo session, MessageRequest request) {
        // ponytail: 재전송 때 원래 delta(와 감정·모션·표정·fallback)는 다시 보여주지 않음 (명세 20). 필요하면 chat_messages에 같이 저장
        return messages.findByConversationIdAndRequestIdAndSender(conversation.getId(), request.requestId(), CHARACTER)
                .map(m -> {
                    long userId = session.userId();
                    ChatMode mode = m.getMode() == null ? ChatMode.BASIC : ChatMode.valueOf(m.getMode());
                    boolean warned = safety.struck(userId, request.requestId());
                    int charged = 0;
                    Credits credits = null;
                    boolean advanced = mode == ChatMode.ADVANCED;
                    if (advanced || m.isVoiceCharged()) {
                        charged = creditQuery.spentFor(userId, request.requestId());
                        credits = tx.execute(s -> creditQuery.current(userId));
                    }
                    return new MessageResponse(
                            request.requestId(),
                            session.characterId(),
                            userMessageId(conversation, request.requestId()),
                            m.getId(),
                            m.getContent(),
                            MateScene.narration(m.getAside()),
                            null,
                            null,
                            null,
                            List.of(new MessageResponse.Line(m.getContent(), null, null)), // 표정처럼 다시 주지 않는다
                            unchanged(userId, session.characterId()),
                            false,
                            null, // audioBase64: 답장 음성은 28 스트리밍 audio 이벤트로만 (명세 28 '음성')
                            mode,
                            charged,
                            credits,
                            warned ? MessageResponse.SAFETY_WARNING : null,
                            null, // 배경은 처음 응답에서만 (재전송은 감정 · 표정처럼 null, 명세 20 '배경')
                            false); // 재전송은 음성 없이 (명세 28 '음성')
                });
    }

    // --- 22 연결 끊기 ---

    /**
     * 연결 끊기 초안. pendingIds = 카드에 넣은 메시지 (카드를 저장할 때 recapped_at 표시).
     * silentIds = 사용자가 한 마디도 안 한 연결의 줄 (첫마디 · 반응 대사뿐, 카드에 안 넣고 카드가 없어도 표시한다)
     */
    /** @param reflect 끊기가 커밋된 뒤 회고를 돌릴지 (이번 연결에 사용자가 말했고 기억이 켜져 있음) */
    public record ClosingDraft(
            List<Long> pendingIds, Optional<String> card, String line, List<Long> silentIds, boolean reflect)
            implements SessionClosingHandler.Draft {}

    /**
     * 연결 끊기 1단계: 트랜잭션 밖에서 이번 세션 대화를 흐름 카드 한 장으로 쓰고(기억 ②, LLM) 마무리 한마디를 고른다(미리 쓴 대사).
     * DB에 쓰지 않는다: LLM을 기다리는 동안 DB 연결을 잡지 않게 (개발 서버 풀 2).
     * 카드에 아직 안 넣은 메시지를 전부 쓴다: 이번 연결 것 + 앞선 종료에서 카드 쓰기가 실패한 것 (2026-11-23부터 지우지 않고 표시).
     * 카드 LLM이 실패하거나 마감을 넘겨도 연결 끊기는 성공해야 하므로 카드 없이 끝낸다 (llm-budget 안).
     */
    public ClosingDraft draft(SessionClosing closing) {
        try {
            return draftOrFail(closing);
        } catch (RuntimeException e) {
            // 초안의 DB 읽기가 실패해도 연결 끊기는 성공해야 한다: 500이면 연결이 안 닫혀 다시 연결이 409였다.
            // null을 돌려주면 close가 잠근 트랜잭션 안에서 LLM을 다시 부르므로, 카드 없는 초안으로
            log.warn("연결 {} 마무리 초안 실패, 카드 없이 끊는다", closing.sessionId(), e);
            return new ClosingDraft(
                    List.of(), Optional.empty(), fixedLines.closingFallback(closing.characterId()), List.of(), false);
        }
    }

    private ClosingDraft draftOrFail(SessionClosing closing) {
        List<ChatMessage> unrecapped = conversations
                .findByUserIdAndCharacterId(closing.userId(), closing.characterId())
                .map(c -> messages.findByConversationIdAndRecappedAtIsNullOrderById(c.getId()))
                .orElse(List.of());
        // 사용자가 한 마디도 안 한 연결(첫마디 · 말 걸기만 받고 끝, 취소한 연결 포함)의 줄은 카드에 넣지 않는다: 반응 대사 · 첫마디도
        // 대화에 남아서(ADR 0047 · 0053) 조용한 연결마다 카드가 생기거나 다음 연결 카드에 "인사"가 섞인다. 연결 단위로 가른다
        // (취소(22 CANCELLED)는 이 단계를 안 거쳐 그 줄이 남으므로, 다음 종료 때 여기서 같이 걸러진다)
        Set<Long> spokeIn = unrecapped.stream()
                .filter(m -> USER.equals(m.getSender()))
                .map(ChatMessage::getSessionId)
                .collect(Collectors.toSet());
        List<ChatMessage> pending = unrecapped.stream()
                .filter(m -> spokeIn.contains(m.getSessionId()))
                .toList();
        List<Long> silentIds = unrecapped.stream()
                .filter(m -> !spokeIn.contains(m.getSessionId()))
                .map(ChatMessage::getId)
                .toList();
        CharacterInfo character = character(closing.characterId());
        String nickname = nickname(closing.userId());
        LlmContext ctx = LlmContext.app(closing.userId(), closing.sessionId(), deadline());
        String header = LocalDate.now(clock.withZone(ClockConfig.KST)).format(CARD_DATE) + " "
                + closing.connectedSeconds() / 60 + "분";

        // 가린 답장 · 안전 위반 턴 · 대체 대사는 카드에도 넣지 않는다 (2026-11-23 · 12-02). 카드에 넣었다는 표시(pendingIds)는 같이 한다
        List<ChatLine> cardLines = promptLines(
                closing.userId(),
                pending.stream().filter(DialogueService::notFallback).toList());
        boolean spoke = cardLines.stream().anyMatch(l -> USER.equals(l.sender())); // 가린 말뿐이면 카드 없음
        CompletableFuture<String> recap = cardLines.isEmpty() || !spoke
                ? null
                : start(() -> closingWriter.recap(
                        character,
                        nickname,
                        header,
                        memoryKeeper.facts(closing.userId(), closing.characterId()),
                        cardLines,
                        Map.of(),
                        ctx));
        // 회고 (v10, ADR 0057 · Generative Agents의 reflection): 이번 연결에 새 기억이 2개 이상이면 '이 사람이 어떤 사람인지' 한 줄을
        // PROFILE 기억으로 (사용자 · 메이트당 한 행, 갈아쓴다). 여기서 정하고 끊기가 커밋된 뒤에 돈다(close): 초안에서 바로 돌리면
        // 끊기가 실패(롤백)해도 기억이 남았고, 두 번 누른 끊기 · 자동 마감이 겹치면 회고가 두 행 생겼다 (12/2). 실패해도 끊기는 그대로
        boolean reflect = spoke && props.current().memoryEnabled();
        // 마무리 한마디는 미리 쓴 대사 (지금 친밀도 단계의 CLOSING 줄, 없으면 공통 대체 문구). LLM 완료 대사는 지웠다 (ADR 0051)
        int stage = relationQuery.stage(closing.userId(), closing.characterId()); // 친밀도 단계 (I-1)
        // 세션마다 한 번 나오는 대사라 순번을 세션이 아니라 사용자 단위로 잇는다: 세션 단위면 늘 그 단계의 첫 줄만 나온다
        // ponytail: 순번은 메모리라 서버를 다시 띄우면 첫 줄부터. 연달아 같은 문장만 피하면 돼서 저장하지 않음
        String text = characterContents
                .next(closing.characterId(), "CLOSING", null, stage, "user-" + closing.userId(), nickname)
                .map(ReactionLine::content)
                .orElseGet(() -> fixedLines.closingFallback(closing.characterId()));

        Optional<String> card = recap == null ? Optional.empty() : await(recap);
        return new ClosingDraft(pending.stream().map(ChatMessage::getId).toList(), card, text, silentIds, reflect);
    }

    /** 연결 끊기 2단계: 연결 끊기 트랜잭션 안에서 초안을 저장하고 완료 대사를 돌려준다. draft가 null이면 여기서 만든다 (자동 마감 배치) */
    @Transactional
    public String close(SessionClosing closing, ClosingDraft draft) {
        ClosingDraft d = draft != null ? draft : draft(closing);
        policy.forget(closing.sessionId()); // 대화 상태는 한 연결 안의 것 (v10)
        // 초안을 쓰는 사이 47 초기화가 그 줄들을 가렸으면(카드에 넣은 것으로 표시됨) 카드를 버린다: 가린 대화가 다음 '지난 만남'에 나왔다
        boolean taken = d.card().isPresent() && messages.existsByIdInAndRecappedAtIsNotNull(d.pendingIds());
        if (d.card().isPresent() && !taken) {
            Conversation conversation = conversation(closing.userId(), closing.characterId());
            recapRepository.save(new ConversationRecap(
                    conversation.getId(), closing.sessionId(), d.card().get(), Instant.now(clock)));
            // 최근 recap-max장만 남긴다. 오래된 흐름은 지워져도 된다 (오래 남길 사실은 기억 ①에 있음)
            List<ConversationRecap> all = recapRepository.findByConversationIdOrderByIdDesc(conversation.getId());
            int keep = props.current().recapMax(); // 한 번만 읽기: 사이에 커지면 subList가 범위를 넘는다
            if (all.size() > keep) recapRepository.deleteAll(all.subList(keep, all.size()));
        }
        // 지우지 않는다: 32 대화방 기록으로 남김 (2026-11-23). 다음 카드에 또 들어가지 않게 표시만.
        // 말 없는 연결의 줄은 카드가 없어도 표시한다: 안 하면 다음 연결 카드에 섞여 "인사를 두 번 했다"가 된다 (2026-12-01)
        List<Long> done = new ArrayList<>(d.silentIds());
        if (d.card().isPresent()) done.addAll(d.pendingIds());
        if (!done.isEmpty()) messages.markRecapped(done, Instant.now(clock));
        // 카드 쓰기에 실패하면 메시지를 남긴다: 다음 종료 때 그 세션 카드에 같이 들어간다
        if (d.reflect() && !taken) reflectAfterCommit(closing);
        return d.line();
    }

    /** 회고 (draft 주석): 이 끊기가 커밋된 뒤에만, 다른 스레드에서 (커밋 직후 그 자리에서 쓰면 끝난 트랜잭션 자원에 묶인다) */
    private void reflectAfterCommit(SessionClosing closing) {
        Instant since = Instant.now(clock).minusSeconds(Math.max(0, closing.connectedSeconds()));
        Runnable run = () -> start(() -> {
            try { // 아무도 이 future를 기다리지 않아서, 여기서 안 잡으면 로그 없이 사라진다
                memoryKeeper.reflect(
                        character(closing.characterId()),
                        closing.userId(),
                        nickname(closing.userId()),
                        since,
                        LlmContext.app(closing.userId(), closing.sessionId(), deadline()));
            } catch (RuntimeException e) {
                log.warn("연결 {} 회고 시작 실패", closing.sessionId(), e);
            }
            return "";
        });
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            run.run();
            return;
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                run.run();
            }
        });
    }

    // --- 공통 ---

    /**
     * 베타 이벤트(2026-11-23): IDLE_TALK(말 걸기 타이머)는 IDLE, 나머지(PRESENT · AWAY · RETURN)는 그대로.
     * IDLE 대사 콘텐츠는 아직 없음 (확정 필요)
     */
    private static String triggerOf(SessionEventInfo event) {
        return event.type().equals("IDLE_TALK") ? "IDLE" : event.type();
    }

    private SessionInfo openSession(long userId, long sessionId) {
        SessionInfo session = sessions.find(sessionId)
                .filter(s -> s.userId() == userId)
                .orElseThrow(() -> new ApiException(DialogueErrorCode.CONNECTION_NOT_FOUND));
        if (!session.inProgress()) {
            throw new ApiException(DialogueErrorCode.CONNECTION_ENDED);
        }
        return session;
    }

    private CharacterInfo character(long characterId) {
        return characters.find(characterId).orElseThrow();
    }

    private String nickname(long userId) {
        return users.find(userId).map(UserProfile::nickname).orElse("");
    }

    /** 처음 대화면 만든다. 같은 사용자의 첫 대화가 동시에 와도 ON CONFLICT로 한 행만 */
    private Conversation conversation(long userId, long characterId) {
        return conversations.findByUserIdAndCharacterId(userId, characterId).orElseGet(() -> {
            conversations.insertIfAbsent(userId, characterId, Instant.now(clock));
            return conversations.findByUserIdAndCharacterId(userId, characterId).orElseThrow();
        });
    }

    private AffinityChange unchanged(long userId, long characterId) {
        RelationView view = relationQuery.view(userId, characterId);
        return new AffinityChange(0, view.points(), view.level(), false, view.stage(), view.stageName());
    }

    /** 지난 세션 흐름 카드를 오래된 것부터 줄마다. 없으면 null */
    private String recaps(long conversationId) {
        // 머리말 날짜에 오늘과의 거리를 붙인다 ("12/02(오늘) 13분"): 없으면 모델이 '지난 만남 = 어제'로 읽었다 (12/2 새벽, 같은 날 연결을 "어제")
        LocalDate today = LocalDate.now(clock.withZone(ClockConfig.KST));
        List<String> cards = recapRepository.findByConversationIdOrderByIdDesc(conversationId).stream()
                .limit(props.current().recapMax())
                .map(r -> MemoryKeeper.dated(r.getContent(), today))
                .collect(java.util.stream.Collectors.toCollection(java.util.ArrayList::new));
        if (cards.isEmpty()) return null;
        java.util.Collections.reverse(cards);
        return String.join("\n", cards);
    }

    /**
     * LLM 입력(답장 이전 대화 · 상태 반응 최근 대화 · 흐름 카드)에 넣을 줄. 신고로 가린 답장(41)과
     * 안전 위반 턴(사용자 말 · 거절 대사, 20 '안전')은 뺀다 (2026-11-23)
     */
    private List<ChatLine> promptLines(long userId, List<ChatMessage> chat) {
        java.util.Set<UUID> struck = safety.struckAmong(
                userId, chat.stream().map(ChatMessage::getRequestId).distinct().toList());
        return lines(chat.stream()
                .filter(m -> !m.hidden() && !struck.contains(m.getRequestId()))
                .toList());
    }

    private static List<ChatLine> lines(List<ChatMessage> chat) {
        return chat.stream()
                .map(m -> new ChatLine(
                        m.getSender(), m.getContent(), MateScene.FALLBACK.equals(m.getAside()) ? null : m.getAside()))
                .toList();
    }

    /** 대체 대사(LLM이 못 써서 미리 쓴 말)는 지난 만남 카드에 넣지 않는다: 메이트가 한 말이 아니라 사고의 흔적이다 */
    private static boolean notFallback(ChatMessage m) {
        return !MateScene.FALLBACK.equals(m.getAside());
    }

    private Optional<ChatMessage> question(Conversation conversation, MessageRequest request) {
        return messages.findByConversationIdAndRequestIdAndSender(conversation.getId(), request.requestId(), USER);
    }

    /** 20 · 28 userMessageId: 이번 requestId의 사용자 말 id (32 messageId, 55로 지움). 없으면(이미 지움) null */
    private Long userMessageId(Conversation conversation, UUID requestId) {
        return messages.findByConversationIdAndRequestIdAndSender(conversation.getId(), requestId, USER)
                .map(ChatMessage::getId)
                .orElse(null);
    }

    /** 서비스 LLM 호출의 마감: 이 시각이 지나면 게이트웨이가 새 호출을 시작하지 않는다 (결과가 버려지므로) */
    private Instant deadline() {
        return Instant.now(clock).plus(props.current().llmBudget());
    }

    private <T> CompletableFuture<T> start(Supplier<T> call) {
        return CompletableFuture.supplyAsync(call, LLM_THREADS)
                .orTimeout(props.current().llmBudget().toMillis(), TimeUnit.MILLISECONDS);
    }

    /** llm-budget 안에 끝나지 않거나 실패하면 빈 값 → 호출한 쪽이 고정 대사를 쓴다 */
    private static <T> Optional<T> await(CompletableFuture<T> call) {
        try {
            return Optional.ofNullable(call.join());
        } catch (CompletionException e) {
            log.warn("LLM 호출 실패, 고정 대사로 대체", e.getCause());
            return Optional.empty();
        }
    }

    private <T> Optional<T> withinBudget(Supplier<T> call) {
        return await(start(call));
    }

    /**
     * 명세 28 '음성': 음성이 끝까지 못 나간 턴(audio_end complete false 또는 조각 0개)이면 깎은 보이스 몫을 돌려준다.
     * 깎았는지는 답장 행의 voice_charged로 본다. 같은 requestId는 한 번만(credit이 source로 막음)
     */
    public void refundVoiceIfCut(Accepted a, VoiceStream.AudioEnd end) {
        // 끝까지 나갔어도 조각이 0개면(읽을 말이 없는 답 · 공급자가 빈 소리) 들은 게 없다: 돌려준다 (명세 28)
        if (end == null || (end.complete() && end.chunks() > 0)) return;
        long userId = a.session().userId();
        messages.findByConversationIdAndRequestIdAndSender(
                        a.conversation().getId(), a.request().requestId(), CHARACTER)
                .filter(ChatMessage::isVoiceCharged)
                .ifPresent(m -> {
                    String title =
                            "보이스 환불 · " + character(a.session().characterId()).name();
                    Boolean refunded = tx.execute(s -> creditCommands.refund(
                            userId, VOICE_COST, title, "voice:" + a.request().requestId()));
                    if (Boolean.TRUE.equals(refunded)) {
                        log.info("음성이 끝까지 못 나가 보이스 {} 환불 (사용자 {}, 조각 {})", VOICE_COST, userId, end.chunks());
                        publisher.publishEvent(new VoiceRefunded(userId, VOICE_COST, Instant.now(clock)));
                    }
                });
    }

    /** 크레딧 내역 문구 (명세 33 · 34): "고급 모드 · 채린" · "보이스 대화 · 채린" · "고급 모드 · 보이스 대화 · 채린" */
    static String spendTitle(boolean advanced, boolean voice, String mate) {
        // 화면(SCR-30) 문구와 같게 '고급 모드' (2026-11-24, 명세 33)
        String what = advanced && voice ? "고급 모드 · 보이스 대화" : advanced ? "고급 모드" : "보이스 대화";
        return what + " · " + mate;
    }
}
