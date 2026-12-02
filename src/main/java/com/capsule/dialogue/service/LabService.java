package com.capsule.dialogue.service;

import com.capsule.common.error.ApiException;
import com.capsule.common.error.CommonErrorCode;
import com.capsule.common.settings.RuntimeSettings;
import com.capsule.common.time.ClockConfig;
import com.capsule.content.api.CharacterQuery;
import com.capsule.content.api.ContentTypes.CharacterInfo;
import com.capsule.content.api.ContentTypes.MateInfo;
import com.capsule.content.api.MateQuery;
import com.capsule.dialogue.client.LlmGateway;
import com.capsule.dialogue.client.LlmJson;
import com.capsule.dialogue.config.DialogueProperties;
import com.capsule.dialogue.config.LlmProperties;
import com.capsule.dialogue.domain.ChatMessage;
import com.capsule.dialogue.domain.DialogueErrorCode;
import com.capsule.dialogue.domain.LabSession;
import com.capsule.dialogue.domain.LabTurn;
import com.capsule.dialogue.domain.LlmUsage;
import com.capsule.dialogue.domain.PromptKey;
import com.capsule.dialogue.dto.ChatInput;
import com.capsule.dialogue.dto.ChatLine;
import com.capsule.dialogue.dto.ChatOutcome;
import com.capsule.dialogue.dto.LabConfig;
import com.capsule.dialogue.dto.LabMeta;
import com.capsule.dialogue.dto.LabSessionRequest;
import com.capsule.dialogue.dto.LabSessionView;
import com.capsule.dialogue.dto.LabTurnView;
import com.capsule.dialogue.dto.LlmContext;
import com.capsule.dialogue.dto.LlmPurpose;
import com.capsule.dialogue.dto.PlaygroundRequest;
import com.capsule.dialogue.dto.PlaygroundResult;
import com.capsule.dialogue.dto.PolicyState;
import com.capsule.dialogue.dto.RatingRequest;
import com.capsule.dialogue.dto.ReactionLine;
import com.capsule.dialogue.dto.UsageSummary;
import com.capsule.dialogue.dto.UsageView;
import com.capsule.dialogue.repository.LabSessionRepository;
import com.capsule.dialogue.repository.LabTurnRepository;
import com.capsule.dialogue.repository.LlmUsageRepository;
import com.capsule.relation.api.RelationTypes.ChatScore;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Function;
import java.util.stream.IntStream;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * LLM 실험실 (ADR 0022): 서비스와 같은 파이프라인·작성기를 실험 조건(LabConfig)으로 불러 품질을 본다.
 * 실제 세션·사용자 데이터는 건드리지 않고, 결과는 실험실 테이블과 llm_usages(source=LAB)에만 남긴다.
 */
@Service
public class LabService {

    /** 반응 trigger (베타 이벤트 2026-11-23: 동작 DROWSY · YAWN · WAVE · HEAD_TURN은 없어짐) */
    private static final List<String> TRIGGERS = List.of("GREETING", "AWAY", "RETURN", "IDLE");

    private static final ExecutorService THREADS = Executors.newVirtualThreadPerTaskExecutor();

    private static final String USAGE_SUMMARY = """
            SELECT (created_at AT TIME ZONE :zone)::date AS day, source, provider, model, purpose,
                   count(*) AS calls,
                   count(*) FILTER (WHERE status = 'ERROR') AS errors,
                   sum(input_tokens) AS input_tokens,
                   sum(output_tokens) AS output_tokens,
                   sum(cache_read_tokens) AS cache_read_tokens,
                   sum(cache_write_tokens) AS cache_write_tokens,
                   sum(cost_usd) AS cost_usd,
                   avg(latency_ms) AS avg_latency_ms,
                   percentile_cont(0.95) WITHIN GROUP (ORDER BY latency_ms) AS p95_latency_ms,
                   count(*) FILTER (WHERE latency_ms > :budgetMs) AS over_budget
            FROM llm_usages
            WHERE created_at >= now() - make_interval(days => :days)
            GROUP BY 1, 2, 3, 4, 5
            ORDER BY 1 DESC, cost_usd DESC""";

    private final LabSessionRepository sessions;
    private final LabTurnRepository turns;
    private final LlmUsageRepository usages;
    private final SceneChatPipeline scene;
    private final PolicyService policy;
    private final ReactionWriter reactionWriter;
    private final ClosingWriter closingWriter;
    private final MemoryKeeper memoryKeeper;
    private final LlmGateway gateway;
    private final CharacterQuery characters;
    private final MateQuery mates;
    private final RuntimeSettings<LlmProperties> llmProps;
    private final RuntimeSettings<DialogueProperties> dialogueProps;
    private final JdbcClient jdbc;
    private final Clock clock;

    public LabService(
            LabSessionRepository sessions,
            LabTurnRepository turns,
            LlmUsageRepository usages,
            SceneChatPipeline scene,
            PolicyService policy,
            ReactionWriter reactionWriter,
            ClosingWriter closingWriter,
            MemoryKeeper memoryKeeper,
            LlmGateway gateway,
            CharacterQuery characters,
            MateQuery mates,
            RuntimeSettings<LlmProperties> llmProps,
            RuntimeSettings<DialogueProperties> dialogueProps,
            JdbcTemplate jdbcTemplate,
            Clock clock) {
        this.sessions = sessions;
        this.turns = turns;
        this.usages = usages;
        this.scene = scene;
        this.policy = policy;
        this.reactionWriter = reactionWriter;
        this.closingWriter = closingWriter;
        this.memoryKeeper = memoryKeeper;
        this.gateway = gateway;
        this.characters = characters;
        this.mates = mates;
        this.llmProps = llmProps;
        this.dialogueProps = dialogueProps;
        this.jdbc = JdbcClient.create(jdbcTemplate);
        this.clock = clock;
    }

    public LabMeta meta() {
        List<LabMeta.Route> routes = Arrays.stream(LlmPurpose.values())
                .map(p -> {
                    LlmProperties.Route r = llmProps.current().route(p);
                    Map<String, String> models = new LinkedHashMap<>();
                    for (String name : List.of("anthropic", "openai")) models.put(name, modelOrNull(name, r));
                    return new LabMeta.Route(p.name(), r.tier(), r.maxTokens(), r.temperature(), models);
                })
                .toList();
        return new LabMeta(
                gateway.defaultProvider(),
                gateway.readiness().entrySet().stream()
                        .sorted(Map.Entry.comparingByKey())
                        .map(e -> new LabMeta.Provider(e.getKey(), e.getValue()))
                        .toList(),
                List.of(SceneChatPipeline.SCENE),
                SceneChatPipeline.SCENE,
                routes,
                Arrays.stream(PromptKey.values())
                        .map(k -> new LabMeta.Key(k.key(), k.format(), k.description()))
                        .toList(),
                // 활성 캐릭터 전부. 모델 없는 준비 중 메이트는 대화할 수 없어 뺀다
                characters.active().stream()
                        .filter(c -> c.model() != null)
                        .map(c -> new LabMeta.Character(
                                c.id(),
                                c.name(),
                                mates.find(c.id())
                                        .map(MateInfo::stageNames)
                                        .filter(Objects::nonNull)
                                        .orElse(List.of())))
                        .toList(),
                TRIGGERS,
                llmProps.current().lab().token() != null
                        && !llmProps.current().lab().token().isBlank());
    }

    // --- 실험 대화방 ---

    public List<LabSessionView> sessions() {
        return sessions.findAllByOrderByIdDesc().stream()
                .map(s -> view(s, List.of(), turns.countByLabSessionId(s.getId())))
                .toList();
    }

    public LabSessionView session(long id) {
        LabSession s = find(id);
        List<LabTurnView> list =
                turns.findByLabSessionIdOrderById(id).stream().map(this::view).toList();
        return view(s, list, list.size());
    }

    public LabSessionView create(LabSessionRequest r) {
        if (r.characterId() == null) throw new ApiException(DialogueErrorCode.CHARACTER_REQUIRED);
        character(r.characterId());
        String pipeline = pipeline(r.pipeline());
        String title = r.title() == null || r.title().isBlank() ? "실험 " + Instant.now(clock) : r.title();
        LabSession s = sessions.save(new LabSession(
                title,
                r.characterId(),
                pipeline,
                LlmJson.write(r.config() == null ? LabConfig.EMPTY : r.config()),
                Instant.now(clock)));
        return view(s, List.of(), 0);
    }

    public LabSessionView update(long id, LabSessionRequest r) {
        LabSession s = find(id);
        if (r.pipeline() != null) pipeline(r.pipeline());
        s.update(r.title(), r.pipeline(), r.config() == null ? null : LlmJson.write(r.config()), Instant.now(clock));
        sessions.save(s);
        return session(id);
    }

    @Transactional
    public LabSessionView reset(long id) {
        LabSession s = find(id);
        turns.deleteBySession(id);
        policy.forget(-id);
        s.touch(Instant.now(clock));
        return view(s, List.of(), 0);
    }

    @Transactional
    public void delete(long id) {
        sessions.delete(find(id)); // 턴은 FK ON DELETE CASCADE
        policy.forget(-id);
    }

    /** 한 턴: 서비스와 같은 파이프라인을 실험 조건으로 부른다. 실패한 턴도 남긴다 (오류를 보려고) */
    public LabTurnView turn(long sessionId, String text) {
        LabSession s = find(sessionId);
        LabConfig config = config(s.getConfig());
        List<ChatLine> history = new ArrayList<>();
        List<LabTurn> past = turns.findByLabSessionIdOrderById(sessionId);
        for (LabTurn t : past) {
            if (t.getReply() == null) continue;
            history.add(new ChatLine(ChatMessage.USER, t.getUserText()));
            // 서비스처럼 메이트 답의 표정 · 지문 칸도 다음 턴 프롬프트에 (chat_messages.aside와 같은 값)
            var aside = t.getTrace() == null ? null : LlmJson.tree(t.getTrace()).get(SceneChatPipeline.ASIDE);
            history.add(new ChatLine(
                    ChatMessage.CHARACTER, t.getReply(), aside == null || aside.isNull() ? null : aside.asString()));
        }
        LlmContext ctx = LlmContext.lab(LlmContext.LAB, config);
        long t0 = System.nanoTime();
        ChatOutcome out = null;
        Integer delta = null;
        ChatScore score = null;
        String error = null;
        try {
            // 대화 상태 (v10, ADR 0057): 실험 대화방도 서비스와 같은 정책. ponytail: 상태 키는 대화방 id의 음수 (connection_id와 안 겹침)
            PolicyService.TurnPlan plan = policy.plan(
                    -sessionId,
                    s.getCharacterId(),
                    config.relationLevelOrDefault(),
                    history,
                    text,
                    config.episode(),
                    ctx);
            out = chatTurn(input(character(s.getCharacterId()), config, history, text, plan.policy()), ctx);
            policy.commit(-sessionId, plan, out.reply());
            // 호감도 (ADR 0058): 서비스처럼 이 턴 점수를 방의 지금 호감도에 더한 만큼. 하루 상한 등 계정 규칙은 없음
            score = plan.score();
            int now = affinity(config, past);
            delta = Math.clamp(now + score.deltaFrom(now), 0, 100) - now;
        } catch (RuntimeException e) {
            error = e.toString();
        }
        int ms = (int) elapsedMs(t0);
        List<LlmUsage> used = usages.findByTraceIdOrderById(ctx.traceId());
        Map<String, Object> trace = new LinkedHashMap<>(out == null ? Map.of() : out.trace());
        if (score != null) trace.put("signal", score.signal().name()); // 화면의 '말 종류'
        LabTurn turn = turns.save(new LabTurn(
                sessionId,
                ctx.traceId(),
                text,
                out == null ? null : out.reply(),
                out == null ? null : out.emotion(),
                delta,
                error,
                ms,
                cost(used),
                LlmJson.write(trace),
                Instant.now(clock)));
        return view(turn, used);
    }

    /** 방의 지금 호감도: 시작 값 + 턴마다 바뀐 만큼, 0~100 */
    static int affinity(LabConfig config, List<LabTurn> list) {
        int sum = list.stream()
                .map(LabTurn::getAffinity)
                .filter(Objects::nonNull)
                .mapToInt(Integer::intValue)
                .sum();
        return Math.clamp(config.affinityOrDefault() + sum, 0, 100);
    }

    @Transactional
    public LabTurnView rate(long turnId, RatingRequest r) {
        LabTurn t = turns.findById(turnId).orElseThrow(() -> new ApiException(DialogueErrorCode.LAB_TURN_NOT_FOUND));
        t.rate(r.score(), r.note());
        return view(t);
    }

    // --- 한 번 실행 (같은 입력을 n번: 답이 얼마나 흔들리는지) ---

    public List<PlaygroundResult> playground(PlaygroundRequest r) {
        CharacterInfo c = character(r.characterId());
        LabConfig config = r.config() == null ? LabConfig.EMPTY : r.config();
        List<ChatLine> history = r.history() == null ? List.of() : r.history();
        String nickname = config.nicknameOrDefault();
        Map<String, Long> pinned = config.pinnedOrEmpty();
        Function<LlmContext, Map<String, Object>> call = switch (r.kind()) {
            case "chat" -> {
                pipeline(r.pipeline());
                String message = required(r.message(), "message");
                yield ctx -> {
                    // 한 번 실행은 상태 없이 시작 (v10: 정책은 서비스와 같게, 상태는 이 호출 안에서만)
                    PolicyService.TurnPlan plan = policy.plan(
                            new PolicyState(),
                            c.id(),
                            config.relationLevelOrDefault(),
                            history,
                            message,
                            config.episode(),
                            ctx);
                    ChatOutcome o = chatTurn(input(c, config, history, message, plan.policy()), ctx);
                    return map("reply", o.reply(), "emotion", o.emotion(), "trace", o.trace());
                };
            }
            case "reaction" -> {
                String trigger = required(r.trigger(), "trigger");
                Integer intensity = "AWAY".equals(trigger) ? (r.intensity() == null ? 1 : r.intensity()) : null;
                yield ctx -> {
                    ReactionLine l = reactionWriter.generate(
                            c,
                            trigger,
                            intensity,
                            config.relationLevelOrDefault(),
                            nickname,
                            config.summary(),
                            // 서비스(19)처럼 최근 몇 줄만
                            PromptVars.tail(history, dialogueProps.current().reactionContextLines()),
                            pinned,
                            ctx,
                            policy.reactionPlan(
                                            new PolicyState(),
                                            c.id(),
                                            config.relationLevelOrDefault(),
                                            trigger,
                                            config.episode())
                                    .facts());
                    return map("content", l.content(), "narration", l.narration(), "emotion", l.emotion());
                };
            }
            // 이번 세션 카드. previousSummary 칸은 '캐릭터가 아는 사실'(줄마다)로 쓴다: 카드에 되풀이하지 않는지 본다
            case "summary" ->
                ctx -> map(
                        "summary",
                        closingWriter.recap(
                                c,
                                nickname,
                                "오늘 " + (r.seconds() == null ? 55 : r.seconds() / 60) + "분",
                                r.previousSummary() == null
                                        ? List.of()
                                        : r.previousSummary()
                                                .lines()
                                                .filter(l -> !l.isBlank())
                                                .toList(),
                                history,
                                pinned,
                                ctx));
            // 기억 만들기 미리보기: 실험 조건의 '아는 사실' + 대화 기록 + 사용자 말 → 결정(무시 · 저장 · 고치기 · 지우기)과 쓸 한 줄. 저장하지 않음
            case "memory" -> {
                String message = required(r.message(), "message");
                yield ctx -> memoryKeeper.preview(
                        c,
                        config.factsOrEmpty(),
                        PromptVars.tail(history, dialogueProps.current().signalContextLines()),
                        message,
                        ctx);
            }
            default -> throw new ApiException(DialogueErrorCode.UNKNOWN_KIND);
        };
        int n = Math.max(1, Math.min(10, r.repeat() == null ? 1 : r.repeat()));
        List<CompletableFuture<PlaygroundResult>> runs = IntStream.rangeClosed(1, n)
                .mapToObj(i -> CompletableFuture.supplyAsync(() -> once(i, call, config), THREADS))
                .toList();
        return runs.stream().map(CompletableFuture::join).toList();
    }

    // --- 호출 기록 ---

    public List<UsageView> recentUsages() {
        return usages.findTop100ByOrderByIdDesc().stream().map(UsageView::from).toList();
    }

    public List<UsageView> trace(UUID traceId) {
        return usages.findByTraceIdOrderById(traceId).stream()
                .map(UsageView::from)
                .toList();
    }

    public List<UsageSummary> usageSummary(int days) {
        return jdbc.sql(USAGE_SUMMARY)
                .param("zone", ClockConfig.KST.getId())
                .param("days", days)
                .param("budgetMs", budgetMs())
                .query(UsageSummary.class)
                .list();
    }

    // --- 공통 (EvalService도 씀) ---

    public static ChatInput input(CharacterInfo c, LabConfig config, List<ChatLine> history, String text) {
        return input(c, config, history, text, null);
    }

    public static ChatInput input(
            CharacterInfo c, LabConfig config, List<ChatLine> history, String text, ChatInput.Policy policy) {
        return new ChatInput(
                c,
                config.nicknameOrDefault(),
                config.relationLevelOrDefault(),
                config.summary(),
                history,
                text,
                config.pinnedOrEmpty(),
                config.factsOrEmpty().stream().map(ChatInput.Note::profile).toList(),
                config.episode(),
                policy);
    }

    public static BigDecimal cost(List<LlmUsage> used) {
        return used.stream()
                .map(LlmUsage::getCostUsd)
                .filter(Objects::nonNull)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    public static long elapsedMs(long startNanos) {
        return (System.nanoTime() - startNanos) / 1_000_000;
    }

    public static LabConfig config(String json) {
        return json == null ? LabConfig.EMPTY : LlmJson.read(json, LabConfig.class);
    }

    /** 서비스(20)와 같은 한 턴 */
    public ChatOutcome chatTurn(ChatInput in, LlmContext ctx) {
        return scene.reply(in, ctx);
    }

    /** 파이프라인 이름 (실험 대화방 · 평가 실행에 저장). 비우면 SCENE, 다른 이름은 모름 (SIMPLE은 2026-11-30에 지움, ADR 0051) */
    public String pipeline(String name) {
        if (name != null && !name.equals(SceneChatPipeline.SCENE))
            throw new ApiException(DialogueErrorCode.UNKNOWN_PIPELINE);
        return SceneChatPipeline.SCENE;
    }

    public CharacterInfo character(long id) {
        return characters.find(id).orElseThrow(() -> new ApiException(DialogueErrorCode.CHARACTER_NOT_FOUND));
    }

    private PlaygroundResult once(int n, Function<LlmContext, Map<String, Object>> call, LabConfig config) {
        LlmContext ctx = LlmContext.lab(LlmContext.LAB, config);
        long t0 = System.nanoTime();
        Map<String, Object> output = null;
        String error = null;
        try {
            output = call.apply(ctx);
        } catch (RuntimeException e) {
            error = e.toString();
        }
        long ms = elapsedMs(t0);
        List<LlmUsage> used = usages.findByTraceIdOrderById(ctx.traceId());
        return new PlaygroundResult(
                n,
                output,
                error,
                ms,
                ms > budgetMs(),
                cost(used),
                used.stream().map(UsageView::from).toList());
    }

    private LabSession find(long id) {
        return sessions.findById(id).orElseThrow(() -> new ApiException(DialogueErrorCode.LAB_SESSION_NOT_FOUND));
    }

    private LabSessionView view(LabSession s, List<LabTurnView> list, long count) {
        return new LabSessionView(
                s.getId(),
                s.getTitle(),
                s.getCharacterId(),
                s.getPipeline(),
                config(s.getConfig()),
                count,
                s.getCreatedAt(),
                s.getUpdatedAt(),
                list);
    }

    private LabTurnView view(LabTurn t) {
        return view(t, usages.findByTraceIdOrderById(t.getTraceId()));
    }

    private LabTurnView view(LabTurn t, List<LlmUsage> used) {
        return new LabTurnView(
                t.getId(),
                t.getTraceId(),
                t.getUserText(),
                t.getReply(),
                t.getEmotion(),
                t.getAffinity(),
                t.getError(),
                t.getLatencyMs(),
                t.getLatencyMs() > budgetMs(),
                t.getCostUsd(),
                LlmJson.tree(t.getTrace()),
                t.getRating(),
                t.getRatingNote(),
                t.getCreatedAt(),
                used.stream().map(UsageView::from).toList());
    }

    private String modelOrNull(String provider, LlmProperties.Route route) {
        try {
            return llmProps.current().model(provider, route);
        } catch (IllegalStateException e) {
            return null;
        }
    }

    /** 서비스의 대체 대사 기준(llm-budget, 명세 19·20). 실험실은 기다리되 넘었는지 표시만 한다 */
    private long budgetMs() {
        return dialogueProps.current().llmBudget().toMillis();
    }

    private static String required(String value, String name) {
        if (value == null || value.isBlank())
            throw new ApiException(CommonErrorCode.INVALID_REQUEST, Map.<String, Object>of("field", name));
        return value;
    }

    /** null 값을 허용하는 순서 있는 Map (Map.of는 null을 못 넣음) */
    private static Map<String, Object> map(Object... kv) {
        Map<String, Object> m = new LinkedHashMap<>();
        for (int i = 0; i < kv.length; i += 2) m.put((String) kv[i], kv[i + 1]);
        return m;
    }
}
