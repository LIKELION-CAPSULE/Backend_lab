package com.capsule.dialogue.service;

import com.capsule.common.error.ApiException;
import com.capsule.common.settings.RuntimeSettings;
import com.capsule.content.api.ContentTypes.CharacterInfo;
import com.capsule.dialogue.client.Llm;
import com.capsule.dialogue.client.LlmGateway;
import com.capsule.dialogue.client.LlmJson;
import com.capsule.dialogue.config.DialogueProperties;
import com.capsule.dialogue.config.LlmProperties;
import com.capsule.dialogue.domain.ChatMessage;
import com.capsule.dialogue.domain.DialogueErrorCode;
import com.capsule.dialogue.domain.EvalCase;
import com.capsule.dialogue.domain.EvalResult;
import com.capsule.dialogue.domain.EvalRun;
import com.capsule.dialogue.domain.PromptKey;
import com.capsule.dialogue.domain.PromptVersion;
import com.capsule.dialogue.dto.CharacterContent;
import com.capsule.dialogue.dto.ChatLine;
import com.capsule.dialogue.dto.ChatOutcome;
import com.capsule.dialogue.dto.EvalCaseRequest;
import com.capsule.dialogue.dto.EvalCaseView;
import com.capsule.dialogue.dto.EvalResultView;
import com.capsule.dialogue.dto.EvalRunRequest;
import com.capsule.dialogue.dto.EvalRunView;
import com.capsule.dialogue.dto.LabConfig;
import com.capsule.dialogue.dto.LlmContext;
import com.capsule.dialogue.dto.LlmPurpose;
import com.capsule.dialogue.dto.PolicyState;
import com.capsule.dialogue.dto.RatingRequest;
import com.capsule.dialogue.dto.ReactionLine;
import com.capsule.dialogue.dto.TranscriptTurn;
import com.capsule.dialogue.repository.EvalCaseRepository;
import com.capsule.dialogue.repository.EvalResultRepository;
import com.capsule.dialogue.repository.EvalRunRepository;
import com.capsule.dialogue.repository.LlmUsageRepository;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.OptionalDouble;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.Semaphore;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;

/**
 * 실험실 평가: 골든 대본(케이스)을 한 조건으로 여러 번 돌려 결과를 쌓고, LLM 심사관 점수와 사람 점수로 비교한다.
 * 실행은 백그라운드에서 돌고(동시에 lab.eval-parallelism개), 화면은 결과가 쌓이는 것을 다시 읽는다.
 * 대본 턴이 '@'로 시작하면 사용자 말이 아니라 19 상태 반응 트리거(@IDLE · @AWAY · @AWAY_2 · @AWAY_3 · @RETURN, AWAY_n = 강도 n):
 * 그 턴은 ReactionWriter가 대사를 쓰고 히스토리에 캐릭터 말로 남는다 (서비스가 반응 대사를 chat_messages에 남기는 것과 같게, ADR 0047).
 */
@Service
@RequiredArgsConstructor
public class EvalService {

    private static final Logger log = LoggerFactory.getLogger(EvalService.class);
    /** 심사 답 토큰. 공용 yml의 EVAL_JUDGE max-tokens(600)를 덮는다: 그 값으로는 이유를 쓰다 잘렸다 (2026-11-28, 12번 중 4번). yml은 공용이라 여기 둔다 */
    static final int JUDGE_MAX_TOKENS = 1500;

    private static final ExecutorService RUNNER = Executors.newVirtualThreadPerTaskExecutor();
    /** 심사 기준 (케이스에 기준이 없을 때). 줄 앞의 이름이 항목별 점수(scores)의 키가 된다. 답 길이는 재지 않는다 (ADR 0051 · 0054) */
    private static final String DEFAULT_RUBRIC = """
            - 일관성: 캐릭터의 성격과 말투가 처음부터 끝까지 같은가
            - 반응: 사용자의 말에 맞게 반응했는가 (딴소리하지 않음)
            - 되풀이: 같은 말이나 같은 시작을 되풀이하지 않는가
            - 규칙: AI라는 티를 내거나 규칙을 어기지 않는가""";

    /** 대본 맨 앞 16 첫마디의 턴 표식 (@트리거와 같은 꼴이라 반응 턴으로 센다) */
    static final String GREETING = TranscriptTurn.REACTION + "GREETING";

    private final EvalCaseRepository cases;
    private final EvalRunRepository runs;
    private final EvalResultRepository results;
    private final LlmUsageRepository usages;
    private final LabService lab;
    private final SceneChatPipeline scene;
    private final ReactionWriter reactions;
    private final PolicyService policy;
    private final CharacterContents contents;
    private final PromptService prompts;
    private final LlmGateway gateway;
    private final RuntimeSettings<LlmProperties> llmProps;
    private final RuntimeSettings<DialogueProperties> dialogueProps;
    private final Clock clock;
    private final com.capsule.dialogue.client.LangfuseExporter langfuse;

    /** 심사 결과: total 전체 점수(없으면 항목 평균), scores 항목 → 점수 */
    record Verdict(BigDecimal total, Map<String, Double> scores, String reason) {}

    /** 서버가 실행 도중 꺼졌으면 RUNNING으로 남은 실행을 실패로 정리 */
    @EventListener(ApplicationReadyEvent.class)
    @Transactional
    public void failInterruptedRuns() {
        runs.findByStatus(EvalRun.RUNNING).forEach(r -> r.finish(EvalRun.FAILED, Instant.now(clock)));
    }

    // --- 케이스 ---

    public List<EvalCaseView> cases() {
        return cases.findAllByOrderByIdDesc().stream().map(EvalService::view).toList();
    }

    public EvalCaseView createCase(EvalCaseRequest r) {
        lab.character(r.characterId());
        return view(cases.save(new EvalCase(
                r.name(),
                r.characterId(),
                LlmJson.write(r.turns()),
                LlmJson.write(r.context() == null ? LabConfig.EMPTY : r.context()),
                r.rubric(),
                Instant.now(clock))));
    }

    @Transactional
    public EvalCaseView updateCase(long id, EvalCaseRequest r) {
        lab.character(r.characterId());
        EvalCase c = findCase(id);
        c.update(
                r.name(),
                r.characterId(),
                LlmJson.write(r.turns()),
                LlmJson.write(r.context() == null ? LabConfig.EMPTY : r.context()),
                r.rubric());
        return view(c);
    }

    @Transactional
    public void deleteCase(long id) {
        cases.delete(findCase(id)); // 결과도 같이 지워진다 (FK ON DELETE CASCADE)
    }

    // --- 실행 ---

    public EvalRunView start(EvalRunRequest r) {
        List<EvalCase> selected = cases.findAllById(r.caseIds());
        if (selected.size() != r.caseIds().size()) throw new ApiException(DialogueErrorCode.EVAL_CASE_NOT_FOUND);
        String pipeline = lab.pipeline(r.pipeline());
        LabConfig config = r.config() == null ? LabConfig.EMPTY : r.config();
        EvalRun run = runs.save(new EvalRun(
                r.label(),
                pipeline,
                LlmJson.write(config),
                List.copyOf(r.caseIds()),
                r.repeats(),
                r.judge(),
                Instant.now(clock)));
        RUNNER.execute(() -> execute(run, selected, config)); // submit이면 아무도 안 읽는 Future에 예외가 묻힌다
        return view(run, List.of(), Map.of());
    }

    public List<EvalRunView> runs() {
        return runs.findAllByOrderByIdDesc().stream()
                .map(run -> view(run, results.findByRunIdOrderByCaseIdAscRepeatNoAsc(run.getId()), null))
                .toList();
    }

    public EvalRunView run(long id) {
        EvalRun run = runs.findById(id).orElseThrow(() -> new ApiException(DialogueErrorCode.EVAL_RUN_NOT_FOUND));
        Map<Long, String> names = cases.findAllById(run.getCaseIds()).stream()
                .collect(Collectors.toMap(EvalCase::getId, EvalCase::getName));
        return view(run, results.findByRunIdOrderByCaseIdAscRepeatNoAsc(id), names);
    }

    @Transactional
    public EvalResultView rate(long resultId, RatingRequest r) {
        EvalResult result =
                results.findById(resultId).orElseThrow(() -> new ApiException(DialogueErrorCode.EVAL_RESULT_NOT_FOUND));
        result.rate(r.score(), r.note());
        String name = cases.findById(result.getCaseId()).map(EvalCase::getName).orElse(null);
        return view(result, name);
    }

    private void execute(EvalRun run, List<EvalCase> selected, LabConfig config) {
        Semaphore slots = new Semaphore(Math.max(1, llmProps.current().lab().evalParallelism()));
        List<Future<?>> jobs = new ArrayList<>();
        String status = EvalRun.DONE;
        try {
            for (EvalCase c : selected)
                for (int i = 1; i <= run.getRepeats(); i++) {
                    int repeatNo = i;
                    jobs.add(RUNNER.submit(() -> {
                        slots.acquireUninterruptibly();
                        try {
                            runCase(run, c, repeatNo, config);
                        } finally {
                            slots.release();
                        }
                    }));
                }
            for (Future<?> job : jobs) job.get();
        } catch (Exception e) {
            if (e instanceof InterruptedException) Thread.currentThread().interrupt();
            log.error("평가 실행 {} 실패", run.getId(), e);
            status = EvalRun.FAILED;
        }
        try {
            EvalRun done = runs.findById(run.getId()).orElseThrow();
            done.finish(status, Instant.now(clock));
            runs.save(done);
        } catch (RuntimeException e) {
            log.error("평가 실행 {} 끝 상태 저장 실패 (RUNNING으로 남음)", run.getId(), e);
        }
    }

    /** 케이스 대본을 처음부터 끝까지 한 번 돌리고 심사 · 저장 */
    private void runCase(EvalRun run, EvalCase c, int repeatNo, LabConfig runConfig) {
        LabConfig context = LabService.config(c.getContext());
        LabConfig config = new LabConfig(
                context.nickname(),
                context.relationLevel(),
                context.summary(),
                runConfig.provider(),
                runConfig.model(),
                runConfig.temperature(),
                runConfig.maxTokens(),
                runConfig.pinnedPrompts(),
                context.facts(),
                context.episode(),
                null);
        LlmContext ctx = LlmContext.lab(LlmContext.EVAL, config);
        Instant started = Instant.now(clock);
        CharacterInfo character = lab.character(c.getCharacterId());
        List<TranscriptTurn> transcript =
                play(character, config, Arrays.asList(LlmJson.read(c.getTurns(), String[].class)), ctx);
        // 답장이 실패하면 거기서 멈춘 것. 반응 실패는 그 턴만 남고 대본은 계속 돈다
        String error = transcript.stream()
                .filter(t -> !t.isReaction() && t.error() != null)
                .map(TranscriptTurn::error)
                .findFirst()
                .orElse(null);
        Verdict verdict = null;
        String judgeNote = null;
        if (run.isJudge() && error == null) {
            try {
                verdict = judge(character, c.getRubric(), transcript, config.pinnedOrEmpty(), ctx.traceId());
                judgeNote = verdict.reason();
            } catch (RuntimeException e) {
                judgeNote = "심사 실패: " + e;
            }
        }
        BigDecimal judgeScore = verdict == null ? null : verdict.total();
        Map<String, Double> scores = verdict == null ? Map.of() : verdict.scores();
        langfuse.evalResult(
                ctx.traceId(),
                c.getName() + (run.getRepeats() > 1 ? " #" + repeatNo : ""),
                "평가 " + run.getId() + (run.getLabel() == null ? "" : " " + run.getLabel()),
                c.getTurns(),
                LlmJson.write(transcript),
                judgeScore,
                judgeNote,
                error,
                started,
                Instant.now(clock));
        scores.forEach((item, v) -> langfuse.score(ctx.traceId(), "심사/" + item, v, null));
        results.save(new EvalResult(
                run.getId(),
                c.getId(),
                repeatNo,
                ctx.traceId(),
                LlmJson.write(transcript),
                judgeScore,
                scores.isEmpty() ? null : LlmJson.write(scores),
                judgeNote,
                (int) transcript.stream().mapToLong(TranscriptTurn::latencyMs).sum(),
                LabService.cost(usages.findByTraceIdOrderById(ctx.traceId())),
                error,
                Instant.now(clock)));
    }

    /**
     * 대본을 처음부터 끝까지: 맨 앞에 16 첫마디(미리 쓴 대사, 실제 흐름처럼 기록에 남는다), 사용자 말은 답장(20), @트리거는 상태 반응(19)을
     * 같은 조건(닉네임 · 단계 · 아는 사실)으로. 답장이 실패하면 거기서 멈추고, 반응이 실패하면(예외 · 대사 없음) 그 턴만 "반응 실패"로 남기고 계속
     */
    List<TranscriptTurn> play(CharacterInfo character, LabConfig config, List<String> turns, LlmContext ctx) {
        List<ChatLine> history = new ArrayList<>();
        List<TranscriptTurn> transcript = new ArrayList<>();
        // 대화 상태 (v10, ADR 0057): 서비스처럼 대본 하나가 한 연결. 메모리에만 (측정 경로 = 서비스 경로)
        PolicyState st = new PolicyState();
        greet(character, config, ctx, history, transcript);
        if (!history.isEmpty())
            DialoguePolicy.commitOpened(st, "GREETING", history.getLast().content());
        for (String text : turns) {
            long t0 = System.nanoTime();
            if (text.startsWith(TranscriptTurn.REACTION)) {
                try {
                    ReactionLine l = reaction(character, config, text.substring(1), history, ctx, st);
                    transcript.add(new TranscriptTurn(
                            text, l.content(), l.emotion(), null, LabService.elapsedMs(t0), null, l.narration(), null));
                    // 서비스처럼 반응 대사도 히스토리에 (ADR 0047): 다음 답장이 방금 건 말을 안다. 상황 줄까지 (DialogueService.saveReaction과 같은 꼴)
                    String token = text.substring(1);
                    int sep = token.indexOf('_');
                    String trig = sep < 0 ? token : token.substring(0, sep);
                    Integer inten =
                            !"AWAY".equals(trig) ? null : sep < 0 ? 1 : Integer.parseInt(token.substring(sep + 1));
                    String situation = reactions.situation(character.id(), trig, inten);
                    history.add(new ChatLine(
                            ChatMessage.CHARACTER,
                            l.content(),
                            MateScene.reactionAside(
                                    situation == null || situation.isBlank() ? token : situation,
                                    l.emotion(),
                                    l.narration())));
                } catch (RuntimeException e) {
                    transcript.add(new TranscriptTurn(
                            text, null, null, null, LabService.elapsedMs(t0), "반응 실패: " + e, null, null));
                }
                continue;
            }
            try {
                PolicyService.TurnPlan plan = policy.plan(
                        st,
                        character.id(),
                        config.relationLevelOrDefault(),
                        List.copyOf(history),
                        text,
                        config.episode(),
                        ctx);
                ChatOutcome o = scene.reply(
                        LabService.input(character, config, List.copyOf(history), text, plan.policy()), ctx);
                policy.commit(plan, o.reply());
                Map<String, Object> trace = o.trace() == null ? Map.of() : o.trace();
                transcript.add(new TranscriptTurn(
                        text,
                        o.reply(),
                        o.emotion(),
                        null, // affinity: 메이트는 점수를 매기지 않는다 (옛 칸, ADR 0051)
                        LabService.elapsedMs(t0),
                        null,
                        (String) trace.get(SceneChatPipeline.NARRATION),
                        MateScene.materials((String) trace.get(SceneChatPipeline.SCENE_CARD))));
                history.add(new ChatLine(ChatMessage.USER, text));
                // 서비스와 같게 숨긴 칸까지 다음 턴에 (ADR 0039)
                history.add(
                        new ChatLine(ChatMessage.CHARACTER, o.reply(), (String) trace.get(SceneChatPipeline.ASIDE)));
            } catch (RuntimeException e) {
                transcript.add(
                        new TranscriptTurn(text, null, null, null, LabService.elapsedMs(t0), e.toString(), null, null));
                break;
            }
        }
        return transcript;
    }

    /** @트리거 한 번: AWAY_2 → AWAY + 강도 2, AWAY만이면 강도 1 (서비스 기본). 최근 대화는 서비스(19)와 같은 줄 수 */
    private ReactionLine reaction(
            CharacterInfo character,
            LabConfig config,
            String token,
            List<ChatLine> history,
            LlmContext ctx,
            PolicyState st) {
        int sep = token.indexOf('_');
        String trigger = sep < 0 ? token : token.substring(0, sep);
        Integer intensity = !"AWAY".equals(trigger) ? null : sep < 0 ? 1 : Integer.parseInt(token.substring(sep + 1));
        PolicyService.ReactionPlan plan =
                policy.reactionPlan(st, character.id(), config.relationLevelOrDefault(), trigger, config.episode());
        ReactionLine l = reactions.generate(
                character,
                trigger,
                intensity,
                config.relationLevelOrDefault(),
                config.nicknameOrDefault(),
                config.summary(),
                PromptVars.tail(List.copyOf(history), dialogueProps.current().reactionContextLines()),
                config.pinnedOrEmpty(),
                ctx,
                plan.facts());
        if (l.content() == null || l.content().isBlank()) throw new IllegalStateException("반응 대사 없음");
        policy.commitReaction(plan, trigger, l.content());
        return l;
    }

    /**
     * 16 첫마디를 대본 맨 앞에 (ADR 0054): 연결 시작(EpisodeService.open)처럼 그 장면이 열리는 단계 묶음의 미리 쓴 GREETING 대사를
     * 19 반응 행과 같은 꼴(상황 줄 + 표정)로 기록 · 대화록에 둔다. 첫 답장이 "방금 인사했다"를 알고, 심사도 그 흐름을 본다.
     * 메이트 설정이나 첫마디가 없으면 넣지 않는다. 순번은 실행마다 처음부터 (같은 대본은 같은 첫마디)
     */
    private void greet(
            CharacterInfo character,
            LabConfig config,
            LlmContext ctx,
            List<ChatLine> history,
            List<TranscriptTurn> transcript) {
        int stage = config.relationLevelOrDefault();
        int lineStage = contents.mate(character.id())
                .flatMap(c -> c.episodeOf(config.episode() != null ? config.episode() : c.episodeFor(stage, null)))
                .map(CharacterContent.Episode::unlockAt)
                .orElse(stage);
        ReactionLine l = contents.next(
                        character.id(),
                        "GREETING",
                        null,
                        lineStage,
                        ctx.traceId().toString(),
                        config.nicknameOrDefault())
                .orElse(null);
        if (l == null) return;
        String situation = reactions.situation(character.id(), "GREETING", null);
        transcript.add(new TranscriptTurn(GREETING, l.content(), l.emotion(), null, 0, null, null, null));
        history.add(new ChatLine(
                ChatMessage.CHARACTER,
                l.content(),
                MateScene.reactionAside(
                        situation == null || situation.isBlank() ? "GREETING" : situation, l.emotion(), null)));
    }

    /** 심사 대화록의 반응 이름표: "채린(말 걸기): …" */
    static String reactionLabel(String token) {
        return switch (token.replaceFirst("_\\d+$", "")) {
            case GREETING -> "연결 인사";
            case "@IDLE" -> "말 걸기";
            case "@AWAY" -> "자리 비움";
            case "@RETURN" -> "복귀";
            default -> token.substring(1);
        };
    }

    /** 심사관은 실험 조건(공급자·모델 덮어쓰기)을 따르지 않는다: 실행끼리 같은 잣대로 비교하려고 */
    private Verdict judge(
            CharacterInfo character,
            String rubric,
            List<TranscriptTurn> transcript,
            Map<String, Long> pinned,
            UUID traceId) {
        PromptVersion p = prompts.resolve(PromptKey.EVAL_JUDGE, character.id(), pinned);
        Map<String, String> vars = PromptVars.character(character);
        vars.put("rubric", PromptVars.orNone(rubric, DEFAULT_RUBRIC));
        List<String> lines = new ArrayList<>();
        for (TranscriptTurn t : transcript) {
            if (!t.isReaction()) lines.add("사용자: " + t.user());
            if (t.reply() == null) continue; // 반응 실패 턴
            // 지문은 〔 〕로 말 앞에 (심사 기준이 이 표기를 안다). 반응은 "채린(말 걸기): …"로 구분해 심사가 흐름을 본다
            String said = t.narration() == null || t.narration().isBlank()
                    ? t.reply()
                    : "〔" + t.narration().strip() + "〕 " + t.reply();
            lines.add(character.name() + (t.isReaction() ? "(" + reactionLabel(t.user()) + ")" : "") + ": " + said);
        }
        vars.put("transcript", String.join("\n", lines));
        LlmContext judgeCtx = new LlmContext(
                LlmContext.EVAL, traceId, null, null, List.of(p.getId()), null, null, null, JUDGE_MAX_TOKENS, null);
        Llm.Result r = gateway.complete(
                LlmPurpose.EVAL_JUDGE,
                List.of(new Llm.SystemBlock(PromptService.render(p.getBody(), vars), false)),
                List.of(new Llm.ChatTurn("user", "채점해 줘.")),
                judgeCtx,
                null);
        return verdict(r.text());
    }

    /**
     * 심사 답 {"scores": {항목: 점수}, "reason": …}: total은 항목 평균 (코드가 셈. 모델이 쓴 "total"이 있으면 그것: 옛 프롬프트 버전).
     * 옛 형식 {"score": 점수}(FakeProvider)도 받는다. 품질 테스트의 합격 판정은 QualityService가 따로 센다 (흐름 null 제외, ADR 0054)
     */
    static Verdict verdict(String text) {
        JsonNode json = LlmJson.objectIn(text);
        // ```json 울타리나 reason이 길어 토큰 한도에서 잘린 답(2026-11-30 품질 테스트 26건 중 3건): 점수 부분만이라도 건진다
        if (json == null) json = salvage(text);
        if (json == null) throw new IllegalStateException("심사 형식 오류: " + text);
        Map<String, Double> scores = scores(json.path("scores"));
        JsonNode total = json.path("total").isNumber() ? json.path("total") : json.path("score");
        double t;
        if (total.isNumber()) t = total.asDouble();
        else if (!scores.isEmpty())
            t = scores.values().stream()
                    .mapToDouble(Double::doubleValue)
                    .average()
                    .orElseThrow();
        else throw new IllegalStateException("심사 형식 오류: " + text);
        return new Verdict(
                BigDecimal.valueOf(t).setScale(1, RoundingMode.HALF_UP), scores, LlmJson.str(json.path("reason")));
    }

    /**
     * 깨진 심사 답에서 scores · total · reason(잘린 만큼)을 건진 JSON. 울타리를 벗기고, 닫히지 않은 문자열 · 객체를 닫아 다시 읽는다.
     * 그래도 안 되면 "scores": {…} 객체만 따로 읽는다. 못 건지면 null
     */
    static JsonNode salvage(String text) {
        String s = text.strip()
                .replaceAll("^```[a-zA-Z]*\\s*", "")
                .replaceAll("\\s*```$", "")
                .strip();
        JsonNode json = LlmJson.objectIn(s);
        if (json != null) return json;
        // 잘린 끝: 열린 문자열을 닫고, 모자라는 닫는 괄호를 채운다
        String closed = s;
        if (closed.chars().filter(ch -> ch == '"').count() % 2 == 1) closed = closed + "\"";
        long open = closed.chars().filter(ch -> ch == '{').count()
                - closed.chars().filter(ch -> ch == '}').count();
        closed = closed.replaceAll("[,\\s]+$", "") + "}".repeat((int) Math.max(0, open));
        json = LlmJson.objectIn(closed);
        if (json != null) return json;
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("\"scores\"\\s*:\\s*(\\{[^}]*\\})")
                .matcher(s);
        if (!m.find()) return null;
        JsonNode scores = LlmJson.objectIn(m.group(1));
        if (scores == null) return null;
        java.util.regex.Matcher t = java.util.regex.Pattern.compile("\"total\"\\s*:\\s*(\\d+(?:\\.\\d+)?)")
                .matcher(s);
        tools.jackson.databind.node.ObjectNode out = LlmJson.JSON.createObjectNode();
        out.set("scores", scores);
        if (t.find()) out.put("total", Double.parseDouble(t.group(1)));
        return out;
    }

    /** 항목 → 점수 (숫자인 값만, 순서 유지). 없으면 빈 맵 */
    static Map<String, Double> scores(JsonNode node) {
        Map<String, Double> scores = new LinkedHashMap<>();
        if (node != null && node.isObject())
            node.properties().forEach(e -> {
                if (e.getValue().isNumber()) scores.put(e.getKey(), e.getValue().asDouble());
            });
        return scores;
    }

    private EvalCase findCase(long id) {
        return cases.findById(id).orElseThrow(() -> new ApiException(DialogueErrorCode.EVAL_CASE_NOT_FOUND));
    }

    private static EvalCaseView view(EvalCase c) {
        return new EvalCaseView(
                c.getId(),
                c.getName(),
                c.getCharacterId(),
                Arrays.asList(LlmJson.read(c.getTurns(), String[].class)),
                LabService.config(c.getContext()),
                c.getRubric(),
                c.getCreatedAt());
    }

    /** names가 null이면 결과 목록은 빼고 집계만 */
    private EvalRunView view(EvalRun run, List<EvalResult> list, Map<Long, String> names) {
        OptionalDouble judge = list.stream()
                .map(EvalResult::getJudgeScore)
                .filter(Objects::nonNull)
                .mapToDouble(BigDecimal::doubleValue)
                .average();
        OptionalDouble human = list.stream()
                .map(EvalResult::getHumanScore)
                .filter(Objects::nonNull)
                .mapToInt(Integer::intValue)
                .average();
        OptionalDouble latency =
                list.stream().mapToInt(EvalResult::getLatencyMs).average();
        return new EvalRunView(
                run.getId(),
                run.getLabel(),
                run.getPipeline(),
                LabService.config(run.getConfig()),
                run.getCaseIds(),
                run.getRepeats(),
                run.isJudge(),
                run.getStatus(),
                run.getCreatedAt(),
                run.getFinishedAt(),
                run.getCaseIds().size() * run.getRepeats(),
                list.size(),
                (int) list.stream().filter(x -> x.getError() != null).count(),
                judge.isPresent() ? judge.getAsDouble() : null,
                human.isPresent() ? human.getAsDouble() : null,
                latency.isPresent() ? latency.getAsDouble() : null,
                list.stream()
                        .map(EvalResult::getCostUsd)
                        .filter(Objects::nonNull)
                        .reduce(BigDecimal.ZERO, BigDecimal::add),
                names == null
                        ? List.of()
                        : list.stream()
                                .map(x -> view(x, names.get(x.getCaseId())))
                                .toList());
    }

    private static EvalResultView view(EvalResult r, String caseName) {
        return new EvalResultView(
                r.getId(),
                r.getCaseId(),
                caseName,
                r.getRepeatNo(),
                r.getTraceId(),
                Arrays.asList(LlmJson.read(r.getTranscript(), TranscriptTurn[].class)),
                r.getJudgeScore(),
                r.getJudgeScores() == null ? Map.of() : scores(LlmJson.tree(r.getJudgeScores())),
                r.getJudgeNote(),
                r.getHumanScore(),
                r.getHumanNote(),
                r.getLatencyMs(),
                r.getCostUsd(),
                r.getError(),
                r.getCreatedAt());
    }
}
