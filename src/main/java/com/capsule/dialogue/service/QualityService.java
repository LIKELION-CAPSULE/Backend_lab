package com.capsule.dialogue.service;

import com.capsule.common.error.ApiException;
import com.capsule.dialogue.client.LlmJson;
import com.capsule.dialogue.config.CharacterContentSeeder;
import com.capsule.dialogue.domain.DialogueErrorCode;
import com.capsule.dialogue.domain.EvalCase;
import com.capsule.dialogue.dto.CharacterContent;
import com.capsule.dialogue.dto.CharacterQuality;
import com.capsule.dialogue.dto.CharacterQuality.Case;
import com.capsule.dialogue.dto.EvalResultView;
import com.capsule.dialogue.dto.EvalRunRequest;
import com.capsule.dialogue.dto.EvalRunView;
import com.capsule.dialogue.dto.LabConfig;
import com.capsule.dialogue.dto.TranscriptTurn;
import com.capsule.dialogue.repository.EvalCaseRepository;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/**
 * 캐릭터 품질 테스트: profile.yml의 quality 칸을 평가 케이스로 만들어 기존 평가 실행(EvalService)으로 돌리고,
 * 끝난 실행을 대본마다 숫자(코드가 셈)와 심사 점수로 통과 · 실패를 매긴다. 에피소드가 여럿이면 에피소드마다 돈다.
 */
@Service
@RequiredArgsConstructor
public class QualityService {

    /** 심사 기준: 메이트 구조 공통. 줄 앞의 이름이 항목별 점수의 키 (대본의 rubric은 '대본 기준' 항목으로 뒤에 붙는다) */
    static final String RUBRIC = """
            - 일관성: 설정의 성격 · 말투가 처음부터 끝까지 같은가 (다른 사람처럼 굴지 않는다)
            - 반응: 상대 말에 맞게 반응했는가 (딴소리, 들은 말을 요약해 되돌려주기, 청하지 않은 조언이 없다)
            - 끝맺음: 같은 틀 · 같은 끝맺음을 되풀이하지 않는가 (질문으로 끝나는 비율과 답 길이는 코드가 따로 세니 채점하지 않는다)
            - 장면: 지금 장면(장소 · 시간 · 상황)과 어긋나는 말을 하지 않는가
            - 형식: 말에 지문 · 이모티콘 · 목록이 섞이지 않는가. 묻지 않았는데 AI 티를 내지 않는가
            - 지문: 〔 〕 안은 지문(말풍선 위에 보이는, 지금 장면 안에서 메이트의 속마음 · 처한 상황)이다. 눈에 보이는 모습 · 동작 묘사 없이 속마음 · 상황을 쓰는가, 지금 장면과 맞는가, 말을 그대로 되풀이하지 않는가, 같은 생각 · 표현을 거듭 쓰지 않는가
            - 흐름: 먼저 건 말(연결 인사 · 말 걸기 · 자리 비움 · 복귀)을 자기가 한 말로 알고 잇는가 (다시 인사하거나 모른 척하지 않는다). 그런 말이 없으면 10
            - 재미: 또 얘기하고 싶어지는가 (자기 얘기 · 취향 · 놀림이 있고 밋밋하지 않다)
            상대 이름은 민준이고 캐릭터는 그 이름을 안다.""";

    /** 먼저 건 말이 없는 대본에서는 심사가 10을 주게 돼 있어 평균을 부풀린다: 그 대본은 이 항목을 null로 두고 평균에서 뺀다 (ADR 0054) */
    static final String FLOW = "흐름";

    // 통과 기준. 2026-11-28 채린 실제 키 40턴(질문 17%)에 여유를 둔 값. 길이는 재기만 하고 막지 않는다 (재미가 먼저)
    static final double MAX_QUESTION_END = 0.4;
    /** 심사 항목 평균(코드가 셈, null 항목 제외)의 하한. 심사 모델이 쓰던 total은 항목 평균보다 늘 낮고 감에 달려 안 쓴다 (ADR 0054) */
    static final double MIN_JUDGE = 7.0;

    /** 예시 베낌: 공백 · 문장부호를 뺀 글에서 이만큼 이어진 글자가 대화 예시의 메이트 말과 같으면 베낀 답 (ADR 0055). 재기만 하고 막지 않는다 */
    static final int COPY_MIN = 10;

    // 말에 섞인 지문은 *…*만: 구조화 출력 뒤 괄호는 "(진짜)" 같은 말이 더 많다 (MateScene.spoken과 같은 기준, ADR 0054)
    private static final Pattern DIRECTION = Pattern.compile("\\*[^*]+\\*");
    private static final Pattern EMOJI = Pattern.compile("[\\x{1F300}-\\x{1FAFF}]|ㅠㅠ|\\^\\^");

    private final EvalCaseRepository cases;
    private final EvalService eval;
    private final CharacterContents contents;
    private final Clock clock;
    private final com.capsule.dialogue.client.LangfuseExporter langfuse;

    /**
     * 대본 하나의 결과. fails가 비면 통과
     *
     * @param turns 캐릭터가 말한 턴 수 (답장 + 반응), reactions 그중 먼저 건 말(16 첫마디 · @트리거 반응) 턴 수
     * @param judge 심사 항목 평균 (코드가 셈, null 항목 제외). 심사를 안 했거나 못 받았으면 null
     * @param judgeScores 심사 항목 → 점수 (없으면 빈 맵). 먼저 건 말이 없는 대본의 흐름은 null
     * @param copied 대화 예시의 메이트 말을 {@link #COPY_MIN}글자 넘게 그대로 쓴 답 (ADR 0055)
     */
    public record Row(
            String name,
            int turns,
            int reactions,
            double questionEnd,
            int midLen,
            int directions,
            int emoji,
            List<String> missing,
            List<String> forbidden,
            int narrated,
            int narrationRepeats,
            List<String> materials,
            BigDecimal judge,
            Map<String, Double> judgeScores,
            String judgeNote,
            List<String> fails,
            List<String> copied) {}

    /**
     * @param pipelineVersion 지금 코드의 파이프라인 버전 (ADR 0048. 실행 당시 버전은 run의 label에)
     * @param judgeItems 심사 항목별 평균 (대본 전체). 어느 기준이 깨지는지 숫자로
     * @param exampleCopy 예시를 베낀 답의 비율 (대본 전체 답 중, ADR 0055)
     */
    public record Report(
            long runId,
            String pipelineVersion,
            String status,
            int done,
            int expected,
            boolean pass,
            Map<String, Double> judgeItems,
            List<Row> rows,
            double exampleCopy) {}

    /** quality 칸의 대본을 케이스로 맞추고(이름이 같으면 고침) 한 번에 돌린다 */
    public EvalRunView start(long characterId, int repeats, boolean judge, LabConfig config) {
        CharacterContent c = content(characterId);
        List<Long> ids = new ArrayList<>();
        for (Case q : CharacterContentSeeder.quality(c.code()).cases(c.code(), c.episodes())) {
            String turns = LlmJson.write(q.turns());
            String context = LlmJson.write(
                    new LabConfig("민준", q.stage(), null, null, null, null, null, null, q.facts(), q.episode(), null));
            EvalCase e = cases.findFirstByName(q.name()).orElse(null);
            if (e == null) e = new EvalCase(q.name(), characterId, turns, context, rubric(c, q), Instant.now(clock));
            else e.update(q.name(), characterId, turns, context, rubric(c, q));
            ids.add(cases.save(e).getId());
        }
        if (ids.isEmpty()) throw new IllegalStateException("characters/" + c.code() + "/profile.yml에 quality 칸이 없음");
        return eval.start(new EvalRunRequest(
                CharacterQuality.PREFIX + c.code() + " v" + c.version() + " · 파이프라인 " + PipelineVersion.CURRENT,
                ids,
                repeats,
                null,
                config,
                judge));
    }

    public Report report(long runId) {
        EvalRunView run = eval.run(runId);
        List<EvalCase> ran = cases.findAllById(run.caseIds());
        if (ran.isEmpty())
            return new Report(
                    runId,
                    PipelineVersion.CURRENT,
                    run.status(),
                    run.done(),
                    run.expected(),
                    false,
                    Map.of(),
                    List.of(),
                    0);
        CharacterContent c = content(ran.getFirst().getCharacterId());
        Map<String, Case> byName = CharacterContentSeeder.quality(c.code()).cases(c.code(), c.episodes()).stream()
                .collect(Collectors.toMap(Case::name, Function.identity()));
        List<String> examples =
                c.examples().stream().map(CharacterContent.Example::mate).toList();
        List<Row> rows = new ArrayList<>();
        for (EvalResultView r : run.results()) {
            Row row = row(r, byName.get(r.caseName()), examples);
            rows.add(row);
            // Langfuse에서 대본마다 통과 · 질문 비율을 걸러 보게. 판정 기준이 코드에 있어서 여기서 보낸다
            langfuse.score(r.traceId(), "품질 통과", row.fails().isEmpty() ? 1 : 0, String.join(" / ", row.fails()));
            langfuse.score(r.traceId(), "질문으로 끝난 비율", row.questionEnd(), null);
        }
        boolean pass = run.done() == run.expected()
                && !rows.isEmpty()
                && rows.stream().allMatch(r -> r.fails().isEmpty());
        int said = rows.stream().mapToInt(Row::turns).sum();
        double copy =
                said == 0 ? 0 : rows.stream().mapToInt(r -> r.copied().size()).sum() / (double) said;
        return new Report(
                runId,
                PipelineVersion.CURRENT,
                run.status(),
                run.done(),
                run.expected(),
                pass,
                judgeItems(rows),
                rows,
                copy);
    }

    /** 심사 항목별 평균 (항목이 있는 대본만, null 점수는 빼고, 처음 나온 순서) */
    static Map<String, Double> judgeItems(List<Row> rows) {
        return rows.stream()
                .flatMap(r -> r.judgeScores().entrySet().stream())
                .filter(e -> e.getValue() != null)
                .collect(Collectors.groupingBy(
                        Map.Entry::getKey, LinkedHashMap::new, Collectors.averagingDouble(Map.Entry::getValue)));
    }

    /** 반응 턴도 답장과 같이 센다 (질문 비율 · 길이 · 지문 등). 몇 번인지는 reactions에 */
    private static Row row(EvalResultView r, Case q, List<String> examples) {
        return row(
                r.caseName(),
                r.transcript().stream().map(TranscriptTurn::reply).toList(),
                r.transcript().stream().map(TranscriptTurn::narration).toList(),
                r.transcript().stream().map(TranscriptTurn::materials).toList(),
                q == null ? List.of() : q.expect(),
                q == null ? List.of() : q.forbid(),
                (int) r.transcript().stream().filter(TranscriptTurn::isReaction).count(),
                r.judgeScores(),
                r.judgeNote(),
                r.error(),
                examples);
    }

    /** 대화 예시 없이 (예시가 없는 메이트 · 테스트) */
    static Row row(
            String name,
            List<String> replies,
            List<String> narrations,
            List<List<String>> materialsPerTurn,
            List<String> expect,
            List<String> forbid,
            int reactions,
            Map<String, Double> judgeScores,
            String judgeNote,
            String error) {
        return row(
                name,
                replies,
                narrations,
                materialsPerTurn,
                expect,
                forbid,
                reactions,
                judgeScores,
                judgeNote,
                error,
                List.of());
    }

    /**
     * 코드가 세는 것: 질문으로 끝난 비율 · 평균 길이 · 말에 섞인 지문 · 이모티콘 · 나와야 할 말 · 나오면 안 되는 말,
     * 지문(말풍선 위)이 있는 턴 · 앞 지문과 첫 두 어절이 같은 턴 · 상황 카드에 들어간 소재, 심사 항목 평균, 대화 예시를 베낀 답
     *
     * @param examples 대화 예시의 메이트 말 (ADR 0055)
     */
    static Row row(
            String name,
            List<String> replies,
            List<String> narrations,
            List<List<String>> materialsPerTurn,
            List<String> expect,
            List<String> forbid,
            int reactions,
            Map<String, Double> judgeScores,
            String judgeNote,
            String error,
            List<String> examples) {
        List<String> said =
                replies.stream().filter(Objects::nonNull).map(String::strip).toList();
        int n = Math.max(1, said.size());
        double questionEnd = said.stream().filter(PromptVars::isQuestion).count() / (double) n; // 되묻기 힌트와 같은 셈
        // 답 길이 가운데 값 (참고로만)
        int midLen = said.stream()
                .mapToInt(String::length)
                .sorted()
                .skip(said.size() / 2)
                .findFirst()
                .orElse(0);
        int directions =
                (int) said.stream().filter(s -> DIRECTION.matcher(s).find()).count();
        int emoji = (int) said.stream().filter(s -> EMOJI.matcher(s).find()).count();
        String all = String.join("\n", said);
        // expect는 "이 중 하나는 나와야 한다": 장면을 말하는 꼴이 여럿이라("내 방" · "방이지" · "침대") 다 나올 수는 없다
        List<String> missing = expect.isEmpty() || expect.stream().anyMatch(all::contains) ? List.of() : expect;
        List<String> forbidden = forbid.stream().filter(all::contains).toList();
        // 지문: 있는 턴 수, 같은 동작으로 여는 턴 수 (첫 두 어절이 앞 지문과 같음. "창밖을 보던" 같은 되풀이), 똑같은 지문
        List<String> told = narrations.stream()
                .filter(s -> s != null && !s.isBlank())
                .map(String::strip)
                .toList();
        java.util.Set<String> openings = new java.util.HashSet<>();
        int repeats = (int) told.stream().filter(s -> !openings.add(opening(s))).count();
        int identical = told.size() - (int) told.stream().distinct().count();
        List<String> materials = materialsPerTurn.stream()
                .filter(Objects::nonNull)
                .flatMap(List::stream)
                .distinct()
                .toList();
        // 심사: 먼저 건 말이 없는 대본의 흐름은 null. 합격 판정은 남은 항목의 평균으로 (ADR 0054)
        Map<String, Double> scores = new LinkedHashMap<>(judgeScores == null ? Map.of() : judgeScores);
        if (reactions == 0 && scores.containsKey(FLOW)) scores.put(FLOW, null);
        java.util.OptionalDouble mean = scores.values().stream()
                .filter(Objects::nonNull)
                .mapToDouble(Double::doubleValue)
                .average();
        BigDecimal judge = mean.isEmpty()
                ? null
                : BigDecimal.valueOf(mean.getAsDouble()).setScale(1, java.math.RoundingMode.HALF_UP);
        List<String> fails = new ArrayList<>();
        if (error != null) fails.add("실행 오류: " + error);
        if (identical > 0) fails.add("똑같은 지문 " + identical);
        // 질문 비율은 턴이 적으면 한두 개로 출렁여서 5턴부터 본다
        if (said.size() >= 5 && questionEnd > MAX_QUESTION_END)
            fails.add("질문으로 끝난 답 " + Math.round(questionEnd * 100) + "%");
        if (directions > 0) fails.add("지문 " + directions);
        if (emoji > 0) fails.add("이모티콘 " + emoji);
        long breaks = said.stream().filter(s -> s.contains("\n")).count();
        if (breaks > 0) fails.add("줄바꿈이 든 답 " + breaks);
        if (!missing.isEmpty()) fails.add("장면 말이 안 나옴 " + missing);
        if (!forbidden.isEmpty()) fails.add("다른 장면 말이 나옴 " + forbidden);
        if (judge != null && judge.doubleValue() < MIN_JUDGE) fails.add("심사 " + judge + "점");
        // 심사를 돌렸는데 점수를 못 받았으면(답이 잘림 등) 통과로 치지 않는다
        if (judge == null && judgeNote != null) fails.add("심사 실패");
        return new Row(
                name,
                said.size(),
                reactions,
                questionEnd,
                midLen,
                directions,
                emoji,
                missing,
                forbidden,
                told.size(),
                repeats,
                materials,
                judge,
                scores,
                judgeNote,
                fails,
                copied(said, examples));
    }

    /** 대화 예시의 메이트 말과 공백 · 문장부호를 뺀 {@link #COPY_MIN}글자가 그대로 이어지는 답 */
    static List<String> copied(List<String> said, List<String> examples) {
        List<String> lines = examples.stream()
                .map(QualityService::bare)
                .filter(e -> e.length() >= COPY_MIN)
                .toList();
        return said.stream()
                .filter(s -> lines.stream().anyMatch(e -> shares(bare(s), e)))
                .toList();
    }

    private static boolean shares(String said, String example) {
        for (int i = 0; i + COPY_MIN <= example.length(); i++)
            if (said.contains(example.substring(i, i + COPY_MIN))) return true;
        return false;
    }

    private static String bare(String s) {
        return s.replaceAll("[\\s\\p{P}\\p{S}]", "");
    }

    /** 지문의 첫 두 어절 (같은 동작으로 여는지 보려고) */
    static String opening(String narration) {
        String[] w = narration.strip().split("\\s+");
        return w.length < 2 ? w[0] : w[0] + " " + w[1];
    }

    /** 심사관은 characters 행의 소개만 받는다: 설정(bible)과 지금 장면을 기준에 같이 넣어 그것으로 채점하게 */
    private static String rubric(CharacterContent c, Case q) {
        String scene = c.at(q.episode() != null ? q.episode() : c.episodeFor(q.stage(), null))
                .episode()
                .prompt()
                .strip(); // 답장(SceneChatPipeline)과 같은 장면
        return RUBRIC
                + (q.rubric() == null ? "" : "\n- 대본 기준: " + q.rubric())
                + "\n\n<설정>\n" + c.bible() + "\n</설정>\n<지금 장면>\n" + scene + "\n</지금 장면>"
                // 심사관이 모르면 캐릭터가 아는 사실(강아지 콩이 등)을 "지어냈다"고 깎는다 (2026-11-28 실제 키)
                + (q.facts().isEmpty() ? "" : "\n<캐릭터가 상대에 대해 이미 아는 것>\n- " + String.join("\n- ", q.facts()));
    }

    private CharacterContent content(long characterId) {
        return contents.find(characterId).orElseThrow(() -> new ApiException(DialogueErrorCode.CONTENT_NOT_FOUND));
    }
}
