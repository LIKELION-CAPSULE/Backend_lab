package com.capsule.dialogue.service;

import com.capsule.dialogue.client.Llm;
import com.capsule.dialogue.client.LlmJson;
import com.capsule.dialogue.domain.CharacterMemory;
import com.capsule.dialogue.domain.ChatMessage;
import com.capsule.dialogue.dto.CharacterContent;
import com.capsule.dialogue.dto.ChatInput;
import com.capsule.dialogue.dto.ChatInput.Note;
import com.capsule.dialogue.dto.ChatLine;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import tools.jackson.databind.JsonNode;

/**
 * 메이트 대화 구조 (ADR 0037): 에피소드가 있는 캐릭터의 답장 프롬프트 조립. LLM을 부르지 않는 순수 함수만 둔다.
 * 답장 전에 도는 LLM은 없다(옛 구조는 FactPicker가 최대 1.5초): 기억은 로어북처럼 키워드로 코드가 고른다.
 * 고정 블록(mate.system: 정체성 · 장면 · 대하는 법 · 답 형식, 캐시) + 상황 카드(이번 턴의 사실, 매번 바뀜).
 * 카드는 지시가 아니라 내용이다 (ADR 0040): 기억 · 로어북, 할 말이 없을 때만 메이트가 꺼낼 소재 하나.
 * 대화는 사용자가 이끈다 (ADR 0042): 말투 · 대화 예시(few-shot)는 넣지 않는다. 예시 문장 · 소품을 되풀이했다
 */
public final class MateScene {

    private MateScene() {}

    /** 원문으로 넘기는 이번 연결 대화 수 (운영 설정 history-lines가 더 크면 그 값) */
    // ponytail: 30줄을 넘는 앞부분은 잊는다. 긴 연결이 흔해지면 연결 안 중간 요약을 붙인다
    public static final int HISTORY = 30;

    public static final int PROFILE_MAX = 8;
    public static final int RECALL_MAX = 3;

    /** 턴마다 넣는 로어북 카드 수 (캐릭터 + 지금 장면) */
    public static final int LORE = 3;

    /** 고정 블록 변수: 바이블 · 규칙 · 이름 · 지금 장면 · 장면 말투 · 답 형식(답의 '표정' 줄) */
    public static Map<String, String> systemVars(CharacterContent c, int stage) {
        Map<String, String> vars = new java.util.LinkedHashMap<>();
        vars.put("bible", c.bible());
        vars.put("rules", c.rules());
        vars.put("speaker", c.speaker());
        vars.put("relation", PromptVars.orNone(c.toneFor(stage), "보통"));
        vars.put("episode", c.episode().prompt().strip());
        vars.put("format", format(c));
        return vars;
    }

    // --- 답 형식: 표정 · 지문 · 말 (2026-11-29). 지문은 대사 위에 보이고(제타처럼), 표정은 화면의 표정 키 ---
    // 예전 답의 속 · 행동 칸(ADR 0039)도 읽는다: 저장된 aside에 남아 있다

    public static final String SPOKEN = "말:";

    /**
     * 답 형식 (mate.system의 {{format}}, 답장 · 상태 반응 공통): 표정 키 · 대사 위 지문 · 말.
     * 표정 · 말투 · 소리는 이름만 (ADR 0053: 설명 줄을 뺐다. 고를 값은 스키마 enum이 막는다). 고정 블록이라 캐시는 그대로
     */
    public static String format(CharacterContent c) {
        String faces = c.expressions().stream().map(e -> "- " + e).collect(Collectors.joining("\n"));
        // 구조화 출력 (ADR 0050): 칸 · 고를 값은 스키마가 막는다. 여기는 칸마다 무엇을 쓰는지만.
        // 지문은 코드가 정한 턴에만 (schema(c, withNarration), ADR 0053): 다른 턴은 스키마가 지문 칸을 빈 값으로 막는다.
        // 지문 정의는 한 줄 (독립 심사 2026-12-01): "소설처럼" · "왜 이렇게 말하는지"는 방금 한 말을 설명하는 메타 지문을 만들었고,
        // "앞 지문을 다시 쓰지 않는다"는 코드가 간격을 둬서 필요 없고, 영상통화 전제는 mate.system 첫 줄과 겹쳤다
        return """
                # 답하는 형식
                칸이 정해진 형식으로 답한다.
                expression: 지금 네 표정. 아래 중 하나
                %s%s
                line: 입으로 하는 말. 메신저처럼 짧게 (따옴표 없이)
                narration: 이 말을 하는 지금 네 속마음과 처한 상황. 근거는 지금 장면과 이 대화에 나온 것뿐이다. 눈에 보이는 것(손 · 시선 같은 동작, 표정, 옷, 배경)은 화면이 보여 주니 쓰지 않는다""".formatted(faces, voiceFormat(c.voice()));
    }

    /** 목소리 칸 안내 (ADR 0045 · 0050). 태그가 없는 메이트는 칸 자체가 없다 */
    private static String voiceFormat(CharacterContent.Voice v) {
        if (v.isEmpty()) return "";
        return "\nvoice: 이 말을 어떤 말투로 할지. 아래 중 하나, 평소 말투면 빈 값\n" + tags(v.delivery())
                + "\nsound: 말 앞에 내는 소리. 아래 중 하나, 없으면 빈 값\n" + tags(v.sounds());
    }

    /** 태그 이름만 (when은 파일에만 둔다, ADR 0053) */
    private static String tags(List<CharacterContent.Voice.Tag> tags) {
        return tags.stream().map(t -> "- " + t.tag()).collect(Collectors.joining("\n"));
    }

    /**
     * 메이트 답 스키마 (구조화 출력, ADR 0050): 표정 · 말투 · 소리는 목록 안(enum)에서만, 말 · 지문은 글.
     * 칸 순서 = 만들어지는 순서: 목소리가 말보다 앞이라 첫 음성 조각에 태그가 붙고, 말이 지문보다 앞이라 첫 대사가 빨리 나온다.
     *
     * @param withNarration 지문을 쓸 턴인지 (ADR 0053: 답장은 {@link #narrate}가 정한 턴에만, 반응은 늘). false면 지문 칸은 빈 값만
     *     허용한다(enum [""]). 칸을 아예 빼면 답 형식 글과 스키마가 어긋나 모델이 지문을 말 칸에 "(narration: …)" · "지문:" ·
     *     "}"로 밀어 넣었다 (v5 1차 실제 키, 세 대본)
     */
    public static JsonNode schema(CharacterContent c, boolean withNarration) {
        Map<String, Object> props = new LinkedHashMap<>();
        props.put("expression", c.expressions().isEmpty() ? STRING : oneOf(c.expressions()));
        if (!c.voice().isEmpty()) {
            props.put("voice", choices(c.voice().delivery()));
            props.put("sound", choices(c.voice().sounds()));
        }
        props.put("line", STRING);
        props.put("narration", withNarration ? STRING : oneOf(List.of("")));
        Map<String, Object> schema = new LinkedHashMap<>();
        schema.put("type", "object");
        schema.put("properties", props);
        schema.put("required", List.copyOf(props.keySet())); // 다 필수: 선택 칸은 필수 칸 뒤로 밀려 순서가 바뀐다
        schema.put("additionalProperties", false);
        return LlmJson.JSON.valueToTree(schema);
    }

    private static final Map<String, Object> STRING = Map.of("type", "string"); // 칸 하나라 순서 문제 없음

    /** enum 칸. 순서를 고정한다(Map.of는 실행마다 순서가 달라 스키마 글이 바뀌면 캐시가 깨진다) */
    private static Map<String, Object> oneOf(List<String> values) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("type", "string");
        m.put("enum", values);
        return m;
    }

    /** 빈 값(평소 말투 · 소리 없음) + 태그 목록 */
    private static Map<String, Object> choices(List<CharacterContent.Voice.Tag> tags) {
        List<String> values = new ArrayList<>();
        values.add("");
        tags.forEach(t -> values.add(t.tag()));
        return oneOf(values);
    }

    /**
     * 답장 · 반응 LLM 결과 → 칸. 구조화 출력(JSON)이면 그 칸, 아니면(구조화 출력을 못 하는 공급자 · 옛 형식) 세 줄 글로 읽는다.
     * 잘린 JSON(토큰 한도)은 IllegalStateException: 부르는 쪽이 대체 대사로
     */
    public static Reply reply(Llm.Result r) {
        String text = r.text() == null ? "" : r.text().strip();
        if (text.startsWith("{")) {
            JsonNode json = LlmJson.objectIn(text);
            if (json != null && json.has("line")) return fromJson(json);
        }
        return parse(SceneChatPipeline.spoken(r));
    }

    static Reply fromJson(JsonNode j) {
        String emotion = blankToNull(LlmJson.str(j.path("expression")));
        String voice = blankToNull(LlmJson.str(j.path("voice")));
        String sound = blankToNull(LlmJson.str(j.path("sound")));
        String narration = blankToNull(LlmJson.str(j.path("narration")));
        if (narration != null) narration = narration.replaceAll("\\s*\\R\\s*", " "); // aside는 줄 단위라 한 줄로
        String line = LlmJson.str(j.path("line"));
        // 저장 · 다음 턴 프롬프트용 숨긴 칸은 예전 줄 모양 그대로 (aside를 읽는 코드가 안 바뀌게)
        String tagged = java.util.stream.Stream.of(sound, voice)
                .filter(java.util.Objects::nonNull)
                .collect(Collectors.joining(", "));
        List<String> aside = new ArrayList<>();
        if (emotion != null) aside.add("표정: " + emotion);
        if (!tagged.isEmpty()) aside.add("목소리: " + tagged);
        if (narration != null) aside.add("지문: " + narration);
        // 줄바꿈은 공백으로: 옛 세 줄 파서 · 스트리밍 중 지문(narration())과 같은 규칙
        return new Reply(
                line == null ? "" : line.replaceAll("\\s*\\R\\s*", " ").strip(),
                narration == null
                        ? null
                        : narration.replaceAll("\\s*\\R\\s*", " ").strip(),
                aside.isEmpty() ? null : String.join("\n", aside),
                emotion,
                tagged.isEmpty() ? null : tagged);
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s;
    }

    /** 답의 표정 줄 → 화면 표정. 없거나 목록 밖이면 null: 표정을 바꾸지 않는다 (명세 19 · 20, 답장 · 반응 같은 규칙) */
    public static String expression(CharacterContent c, String picked) {
        return picked != null && c.expressions().contains(picked) ? picked : null;
    }

    /** 19 반응 대사의 숨긴 칸 첫 줄: 그때 일어난 일 (DialogueService.saveReaction). 프롬프트에서는 사용자 차례로 옮긴다 */
    public static final String SITUATION = "상황: ";

    /** 숨긴 칸의 상황 줄 내용. 반응 대사가 아니면 null */
    static String situationOf(String aside) {
        if (aside == null) return null;
        return aside.lines()
                .filter(r -> r.startsWith(SITUATION))
                .map(r -> r.substring(SITUATION.length()).strip())
                .findFirst()
                .orElse(null);
    }

    /** 숨긴 칸에서 상황 줄을 뺀 것. 남는 게 없으면 null */
    static String withoutSituation(String aside) {
        if (aside == null) return null;
        String kept = aside.lines().filter(r -> !r.startsWith(SITUATION)).collect(Collectors.joining("\n"));
        return kept.isBlank() ? null : kept;
    }

    /** 앞 답의 숨긴 칸에서 지문 · 목소리 줄을 뺀 것 (표정 줄만). 남는 게 없으면 null */
    static String withoutNarration(String aside) {
        if (aside == null) return null;
        String kept = aside.lines()
                .filter(r -> !r.strip().startsWith("지문") && !r.strip().startsWith("목소리"))
                .collect(Collectors.joining("\n"));
        return kept.isBlank() ? null : kept;
    }

    private static final Pattern LABEL = Pattern.compile("^\\s*(속|행동|표정|목소리|지문|말)\\s*[:：]\\s*(.*)$");
    private static final Pattern NARRATION =
            Pattern.compile("(?ms)^\\s*지문\\s*[:：]\\s*(.*?)(?=^\\s*(?:속|행동|표정|목소리|말)\\s*[:：]|\\z)");
    /** 다 온 목소리 줄 (줄바꿈까지 와야 이름이 끝난 것) */
    private static final Pattern VOICE_LINE = Pattern.compile("(?m)^\\s*목소리\\s*[:：][ \\t]*(.*?)[ \\t]*\\R");

    private static final Pattern INLINE_NARRATION = Pattern.compile("\\*([^*\\n]{1,300})\\*");
    /** 스트리밍 중에 칸 이름이 다 오기 전 ("지", "표정", "목소", "말") */
    private static final Pattern PARTIAL_LABEL = Pattern.compile("(속|행|행동|표|표정|목|목소|목소리|지|지문|말)\\s*");

    /**
     * @param narration 지문 (대사 위에 보임). 없으면 null
     * @param aside 대사 밖의 칸(표정 · 목소리 · 지문 줄, 다음 턴 프롬프트용). 없으면 null @param emotion 표정 줄. 없으면 null
     * @param voice 목소리 줄 (ADR 0045, 음성 태그 이름). 없으면 null
     */
    public record Reply(String line, String narration, String aside, String emotion, String voice) {

        public Reply(String line, String narration, String aside, String emotion) {
            this(line, narration, aside, emotion, null);
        }
    }

    /** 스트리밍 중인 답에서 다 온 목소리 줄 (ADR 0045). 아직 없으면 null */
    public static String voiceLine(String raw) {
        if (raw == null) return null;
        if (raw.stripLeading().startsWith("{")) {
            // 구조화 출력 (ADR 0050): 말 칸이 시작됐으면 그 앞의 말투 · 소리 칸은 다 왔다
            if (ReplyStream.field(raw, "line") == null) return null;
            String tagged = java.util.stream.Stream.of(ReplyStream.field(raw, "sound"), ReplyStream.field(raw, "voice"))
                    .filter(s -> s != null && !s.isBlank())
                    .collect(Collectors.joining(", "));
            return tagged.isEmpty() ? null : tagged;
        }
        java.util.regex.Matcher m = VOICE_LINE.matcher(raw);
        return m.find() ? m.group(1) : null;
    }

    /**
     * 모델 답을 칸으로 나눈다. '말:' 뒤가 대사, '지문:' 뒤가 지문(여러 줄이면 이어 붙임). '말:'이 없으면 칸 이름이 붙은 줄을 뺀
     * 나머지가 대사: 형식을 어겨도 표정 줄이 화면에 나가지 않게. 대사가 하나도 없으면(표정 · 지문만 오고 끊김) line은 빈 값:
     * 부르는 쪽이 대체 대사로 넘긴다 (칸 이름이 화면 · 음성으로 나가지 않게)
     */
    public static Reply parse(String raw) {
        if (raw.stripLeading().startsWith("{")) { // 구조화 출력 원문 (실험실에 붙여 넣은 답 등, ADR 0050)
            JsonNode json = LlmJson.objectIn(raw);
            if (json != null && json.has("line")) return fromJson(json);
        }
        List<String> aside = new ArrayList<>();
        List<String> spoken = new ArrayList<>();
        List<String> told = new ArrayList<>();
        List<String> loose = new ArrayList<>();
        String emotion = null;
        String voice = null;
        List<String> open = null; // 다음 줄을 이어 붙일 칸 (말 · 지문)
        for (String row : raw.strip().split("\\R")) {
            java.util.regex.Matcher m = LABEL.matcher(row);
            if (m.matches()) {
                String label = m.group(1);
                open = label.equals("말") ? spoken : label.equals("지문") ? told : null;
                if (open != null) open.add(m.group(2));
                else aside.add(label + ": " + m.group(2).strip());
                if (label.equals("표정")) emotion = m.group(2).strip();
                if (label.equals("목소리")) voice = m.group(2).strip();
            } else if (open != null) open.add(row);
            else if (!row.isBlank()) loose.add(row);
        }
        // '말:' 칸 이름을 빼먹고 지문 다음 줄에 대사를 쓴 답 (2026-11-29 실제 키, 서도현 첫 인사): 지문에 이어 붙은 마지막 줄이 대사
        if (spoken.isEmpty() && joined(loose).isEmpty()) {
            for (int i = told.size() - 1; i >= 1; i--) {
                if (told.get(i).isBlank()) continue;
                spoken.add(told.remove(i));
                break;
            }
        }
        String line = joined(spoken.isEmpty() ? loose : spoken);
        String narration = joined(told);
        if (narration.isEmpty()) {
            // 칸 이름 없이 *지문*을 대사에 섞어 쓴 답 (상태 반응 fast 모델에서 나옴, 2026-11-29 QA): *…*를 지문으로 옮긴다
            java.util.regex.Matcher star = INLINE_NARRATION.matcher(line);
            List<String> lifted = new ArrayList<>();
            while (star.find()) lifted.add(star.group(1).strip());
            if (!lifted.isEmpty()) {
                narration = String.join(" ", lifted);
                line = INLINE_NARRATION
                        .matcher(line)
                        .replaceAll("")
                        .replaceAll("\\s{2,}", " ")
                        .strip();
            }
        }
        if (!narration.isEmpty()) aside.add("지문: " + narration);
        return new Reply(
                line,
                narration.isEmpty() ? null : narration,
                aside.isEmpty() ? null : String.join("\n", aside),
                emotion,
                voice == null || voice.isEmpty() ? null : voice);
    }

    private static String joined(List<String> rows) {
        return rows.stream().map(String::strip).filter(s -> !s.isEmpty()).collect(Collectors.joining(" "));
    }

    /** 지문 (명세 20 · 28 · 32 narration): 저장된 aside나 스트리밍 중인 답에서. 스트리밍 중이면 지금까지 온 만큼. 없으면 null */
    public static String narration(String text) {
        if (text == null) return null;
        if (text.stripLeading().startsWith("{")) { // 구조화 출력 (ADR 0050): 지금까지 온 지문 칸
            String s = ReplyStream.field(text, "narration");
            return s == null || s.isBlank() ? null : s.replaceAll("\\R", " ").strip();
        }
        String[] rows = text.split("\\R");
        if (rows.length > 1
                && PARTIAL_LABEL.matcher(rows[rows.length - 1].strip()).matches())
            text = text.substring(0, text.lastIndexOf(rows[rows.length - 1])); // 다음 칸 이름이 오는 중
        java.util.regex.Matcher m = NARRATION.matcher(text);
        if (!m.find()) return null;
        String s = m.group(1).replaceAll("\\R", " ").strip();
        return s.isEmpty() ? null : s;
    }

    /** 스트리밍 중인 답에서 지금까지의 대사. 숨긴 칸만 왔으면 null, 칸 이름 없이 쓰는 답이면 null(ReplyStream이 본다) */
    static String partialSpoken(String raw) {
        java.util.regex.Matcher m = Pattern.compile("(?m)^\\s*말\\s*[:：]\\s*").matcher(raw);
        if (m.find()) {
            String rest = raw.substring(m.end());
            // 순서를 어겨 말 뒤에 다른 칸이 오면 거기서 끊고, 칸 이름이 오는 중인 마지막 줄("표", "지문")은 기다린다
            java.util.regex.Matcher next =
                    Pattern.compile("(?m)^\\s*(?:속|행동|표정|목소리|지문)\\s*[:：]").matcher(rest);
            if (next.find()) rest = rest.substring(0, next.start());
            String[] rows = rest.split("\\R", -1);
            if (rows.length > 1
                    && PARTIAL_LABEL.matcher(rows[rows.length - 1].strip()).matches())
                rest = rest.substring(0, rest.length() - rows[rows.length - 1].length());
            // '말:'까지만 온 때(대사 전)도 메이트 형식이다: null(형식 아님)을 주면 부르는 쪽이 일반 글로 보고
            // 표정 · 지문 칸까지 통째로 흘린다 (2026-11-29 운영 QA). 빈 값 = 아직 대사 없음
            return rest.replaceAll("\\R", " ").strip();
        }
        String first = raw.strip().split("\\R", 2)[0];
        // 칸 이름이 다 오기 전("표", "지")도 기다린다: 다른 칸 첫 글자가 대사로 나가지 않게
        return LABEL.matcher(first).matches() || PARTIAL_LABEL.matcher(first).matches() ? "" : null;
    }

    // 그날의 기분(MOODS, PRD 8 M-1~5 임시값)은 v5에서 뺐다 (ADR 0053): 이유 없는 기분을 매 턴 지시하던 줄

    // --- 코드가 세서 정하는 것 (ADR 0053): 지문을 둘 턴 · 그 턴에만 넣는 한 줄 ---

    /**
     * 이번 답에 지문 칸을 둘지: 이번 연결에 메이트 답이 아직 없거나, 최근 메이트 줄 두 개(19 반응 포함)에 지문이 없을 때만.
     * 지문은 많아야 세 답에 하나 (매 답마다 쓰면 같은 생각 · 소품을 되풀이했다). 반응 직후를 늘 지문으로 치던 조건은 뺐다:
     * 반응은 늘 지문까지 써서 지문이 연달아 나오고 같은 생각이 겹쳤다 (독립 심사 2026-12-01)
     */
    static boolean narrate(List<ChatLine> history) {
        List<ChatLine> mate = history.stream()
                .filter(l -> !ChatMessage.USER.equals(l.sender()))
                .toList();
        return mate.isEmpty() || PromptVars.tail(mate, 2).stream().allMatch(l -> narration(l.aside()) == null);
    }

    /** 세는 창: 최근 메이트 답 수 */
    static final int RECENT = 5;

    static final String NO_ASKING = "이번 답: 묻지 않고 받는다";
    static final String VARY_ENDING = "이번 답: 말끝을 바꾼다";

    /**
     * 그 턴에만 넣는 한 줄 (카드 끝, 조건이 맞을 때만): 최근 {@link #RECENT}개 메이트 답 중 질문({@link PromptVars#isQuestion})으로
     * 끝나는 게 둘 이상이면 묻지 말라고 (셋이면 다섯 턴 대본에서 네 답이 연속 되묻고 나서야 걸렸다, v5 1차 측정), 말끝(문장부호를 뺀
     * 끝 두 글자)이 같은 답이 셋 이상이면 말끝을 바꾸라고. 늘 넣는 규칙은 답을 평균으로 눌렀다 (ADR 0042 · 0053)
     */
    static List<String> hints(List<ChatLine> history) {
        List<String> said = PromptVars.tail(
                history.stream()
                        .filter(l -> !ChatMessage.USER.equals(l.sender()))
                        .map(l -> l.content().strip())
                        .toList(),
                RECENT);
        List<String> out = new ArrayList<>();
        if (said.stream().filter(PromptVars::isQuestion).count() >= 2) out.add(NO_ASKING);
        Map<String, Long> endings = said.stream()
                .map(MateScene::ending)
                .filter(e -> !e.isEmpty())
                .collect(Collectors.groupingBy(e -> e, Collectors.counting()));
        if (endings.values().stream().anyMatch(n -> n >= 3)) out.add(VARY_ENDING);
        return out;
    }

    /** 말끝: 문장부호 · 기호 · 공백을 뗀 끝 두 글자. 두 글자가 안 되면 빈 값 */
    static String ending(String said) {
        String s = said.replaceAll("[\\p{P}\\p{S}\\s]+$", "");
        return s.length() < 2 ? "" : s.substring(s.length() - 2);
    }

    /** 사용자 말에 키워드가 하나라도 있는지 (로어북 loreFor와 같은 규칙: {@link CharacterContent#hit}) */
    public static boolean hit(List<String> keys, String message) {
        return CharacterContent.hit(keys, message);
    }

    /** 늘 알고 있는 것: PROFILE을 중요한 것부터 (같으면 최근 것부터) */
    public static List<Note> known(List<Note> notes) {
        return byImportance(notes.reversed().stream().filter(n -> CharacterMemory.PROFILE.equals(n.kind())));
    }

    /** 방금 말에 떠오른 기억: 키워드가 걸린 EVENT · THREAD. 키워드가 없는 기억은 내용의 낱말로 (안 그러면 영영 떠오르지 않는다, ADR 0047) */
    public static List<Note> recalled(List<Note> notes, String message) {
        return byImportance(notes.reversed().stream()
                        .filter(n -> !CharacterMemory.PROFILE.equals(n.kind())
                                && hit(n.keys().isEmpty() ? words(n.content()) : n.keys(), message)))
                .stream()
                .limit(RECALL_MAX)
                .toList();
    }

    /** 기억 내용의 낱말(두 글자 이상). 주어 '사용자'와 날짜는 뺀다 */
    static List<String> words(String content) {
        return java.util.Arrays.stream(content.split("[^\\p{L}\\p{N}]+"))
                .filter(w ->
                        w.length() >= 2 && !w.startsWith("사용자") && !w.chars().allMatch(Character::isDigit))
                .toList();
    }

    /** 지난번에 하다 만 이야기: 이번 연결에서 사용자가 처음 말할 때만 (최근 2개) */
    public static List<Note> threads(List<Note> notes, boolean firstTurn) {
        if (!firstTurn) return List.of();
        return notes.reversed().stream()
                .filter(n -> CharacterMemory.THREAD.equals(n.kind()))
                .limit(2)
                .toList();
    }

    private static List<Note> byImportance(java.util.stream.Stream<Note> notes) {
        return notes.sorted(Comparator.comparingInt(Note::importance).reversed())
                .limit(PROFILE_MAX)
                .toList();
    }

    /**
     * 할 말이 떨어졌다는 말: 심심하다 · 아무 얘기나 해 달라는 말이거나, 자음 · 말줄임뿐인 말("ㅇㅇ", "ㅋㅋㅋ", "…")이 두 턴 연속이고
     * 그 사이 메이트 말이 질문이 아닐 때. 이때만 메이트가 소재를 꺼낸다 (ADR 0042). 정해진 턴마다 꺼내던 때는 하던 얘기가 끊겼고
     * (PM 테스트 2026-11-30), "ㅇㅇ" 한 번에 꺼내던 때도 끊겼다: 질문에 "ㅇㅇ"은 답이고, 얘기 듣다 "ㅋㅋ" 한 번은 할 말이 없는 게
     * 아니다 (독립 심사 2026-12-01, 잇기 대본의 소재 이름과 심사 평이 1:1로 맞았다)
     */
    static boolean quiet(String said, List<ChatLine> history) {
        if (hit(BORED, said)) return true;
        if (!reactionOnly(said)) return false;
        String lastUser = null;
        String lastMate = null;
        for (ChatLine l : history.reversed()) {
            if (ChatMessage.USER.equals(l.sender())) {
                if (lastUser == null) lastUser = l.content();
            } else if (lastMate == null) lastMate = l.content();
            if (lastUser != null && lastMate != null) break;
        }
        return lastUser != null && reactionOnly(lastUser) && (lastMate == null || !PromptVars.isQuestion(lastMate));
    }

    /** 자음 · 말줄임뿐인 말("ㅇㅇ", "ㅋㅋㅋ", "…"): 뜻이 없어 기억할 것도 없다 */
    static boolean reactionOnly(String said) {
        return JAMO.matcher(said == null ? "" : said.strip()).matches();
    }

    // 자음 · 말줄임만: "ㅠㅠ"(모음) · "??"(되묻기)는 할 말이 없는 게 아니다
    private static final Pattern JAMO = Pattern.compile("[ㄱ-ㅎ\\s.…~!]+");
    // 뜻이 분명한 꼴만: "뭔 얘기 하는 거야?" · "영화 얘기해 줘"는 하던 얘기다
    private static final List<String> BORED =
            List.of("심심", "할 말 없", "할 말이 없", "아무 얘기", "아무 말이나", "무슨 얘기 할까", "무슨 얘기 하지", "뭔 얘기 하지", "말 좀 해 봐", "놀아 줘");

    /** 지금 장면의 소재 하나 (랜덤). 소재가 없으면 null */
    // ponytail: 랜덤이라 한 연결에서 같은 소재가 또 나올 수 있다 (장면마다 100개 안팎이라 드묾). 거슬리면 연결마다 꺼낸 것을 저장한다
    static String topic(CharacterContent c) {
        List<String> pool = c.episode() == null ? List.of() : c.episode().topics();
        return pool.isEmpty()
                ? null
                : pool.get(java.util.concurrent.ThreadLocalRandom.current().nextInt(pool.size()));
    }

    /** 말 걸기(IDLE) 반응에서 메이트가 꺼낼 얘기 줄. 소재가 없으면 null (반응 카드의 기본 줄) */
    static String idleTalk(CharacterContent c) {
        String t = topic(c);
        return t == null ? null : "이번 말: 한동안 조용해서 네가 먼저 말을 건다. 꺼낼 만한 얘기: " + t;
    }

    static final String TOPIC = "할 말이 없어 보이면 꺼낼 만한 네 쪽 얘기: ";

    /** 지난 연결 흐름 카드 칸 (답장 · 반응 카드 공통). 오래된 것부터 */
    static final String PAST = "<지난 만남들>\n";

    /**
     * 이번 턴의 사실 (기억 · 로어북) + 할 말이 없을 때만 소재 하나 + 코드가 센 조건이 맞을 때만 한 줄 (맨 끝).
     * 칸 제목은 이름뿐, 지시문은 없다 (ADR 0053). 기억 · 로어북의 '사용자'는 상대 이름으로
     */
    public static String card(CharacterContent c, ChatInput in) {
        List<ChatLine> history = in.history();
        int turn = SceneChatPipeline.userTurns(history);
        String said = in.userMessage();
        String name = PromptVars.name(in.nickname());
        List<String> L = new ArrayList<>();
        L.add("<상황>");
        // 실제 날짜 · 요일은 넣지 않는다: 날짜 셈에만 쓰라고 해도 평일 방과 후 장면에서 "오늘 토요일"이 나왔다 (E-8, 2026-11-28 실제 키)
        L.add("상대: " + name);
        section(L, "네가 아는 이 사람", known(in.notes()), name);
        List<Note> threads = threads(in.notes(), turn == 0);
        section(L, "하다 만 이야기 (오늘 한 번 묻는다)", threads, name);
        List<Note> recalled = recalled(in.notes(), said).stream()
                .filter(n -> !threads.contains(n))
                .toList();
        section(L, "방금 말에 떠오른 기억", recalled, name);
        // 로어북: 상대의 말(바로 앞 말 · 방금 말)에서 찾는다. 고백 뒤에 "장난 아닌데"가 와도 카드가 한 턴 더 남는다.
        // 메이트 자신의 답에서는 찾지 않는다: 자기가 "딸기우유"라고 하면 다음 턴에 그 카드가 다시 들어와 같은 소품을 되풀이했다
        // (2026-11-28 품질 테스트 184턴: 설정 카드가 걸린 78번 중 76번이 자기 앞 답, 상대 말은 2번)
        // 바로 앞 말 = 마지막 사용자 줄 (답장 · 반응 대사가 그 뒤에 몇 줄 있어도)
        List<CharacterContent.Lore> lore = c.loreFor(
                history.reversed().stream()
                                .filter(l -> ChatMessage.USER.equals(l.sender()))
                                .map(ChatLine::content)
                                .findFirst()
                                .orElse("")
                        + " " + said,
                LORE);
        if (!lore.isEmpty())
            L.add("<방금 나온 얘기에 대해>\n"
                    + lore.stream()
                            .map(l -> "- " + l.title() + ": "
                                    + PromptVars.subject(l.text().strip(), name))
                            .collect(Collectors.joining("\n")));
        if (in.summary() != null && !in.summary().isBlank()) L.add(PAST + in.summary());
        // 길이 · 피할 것 같은 지시는 넣지 않는다: 제약이 쌓이면 답이 평균으로 수렴한다 (2026-11-29). 카드는 소재만
        String topic = quiet(said, history) ? topic(c) : null;
        if (topic != null) L.add(TOPIC + topic);
        L.addAll(hints(history)); // 코드가 센 조건이 맞는 턴에만 (ADR 0053)
        L.add("</상황>");
        return String.join("\n", L);
    }

    /**
     * 품질 테스트용: card가 이번 턴에 넣은 소재 이름. 설정 카드는 "설정: 제목", 꺼낸 소재는 "소재: 글",
     * 그 밖의 칸은 칸 이름 (아는 사람 · 하다 만 이야기 · 떠오른 기억 · 지난 만남)
     */
    public static List<String> materials(String card) {
        if (card == null) return List.of();
        List<String> out = new ArrayList<>();
        String section = "";
        for (String line : card.split("\n")) {
            if (line.startsWith("<") && line.endsWith(">")) {
                section = line;
                if (line.startsWith("<네가 아는")) out.add("아는 사람");
                else if (line.startsWith("<하다 만 이야기")) out.add("하다 만 이야기");
                else if (line.startsWith("<방금 말에 떠오른")) out.add("떠오른 기억");
                else if (line.startsWith("<지난 만남")) out.add("지난 만남");
            } else if (line.startsWith(TOPIC))
                out.add("소재: " + line.substring(TOPIC.length()).strip());
            else if (section.startsWith("<방금 나온 얘기에 대해") && line.startsWith("- ") && line.contains(":"))
                out.add("설정: " + line.substring(2, line.indexOf(':')).strip());
        }
        return out;
    }

    private static void section(List<String> L, String title, List<Note> notes, String name) {
        if (notes.isEmpty()) return;
        L.add("<" + title + ">\n- "
                + notes.stream().map(n -> PromptVars.subject(n.content(), name)).collect(Collectors.joining("\n- ")));
    }

    /**
     * 대사만: 모델이 그래도 쓴 지문(*웃으며*, (한숨))을 뗀다. 떼고 남는 게 없으면 원문.
     */
    // ponytail: 스트리밍으로 이미 나간 글은 못 뗀다 (저장되는 글만 깨끗). 실제 키 테스트에서 지문이 나오면 스트림 필터를 붙인다
    public static String spoken(String reply) {
        String out = reply.replaceAll("\\*[^*\\n]{1,60}\\*", "")
                .replaceAll("\\([^()\\n]{1,60}\\)", "")
                .replaceAll("[ \\t]{2,}", " ")
                .strip();
        return out.isEmpty() ? reply : out;
    }
}
