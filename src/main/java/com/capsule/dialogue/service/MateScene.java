package com.capsule.dialogue.service;

import com.capsule.dialogue.domain.CharacterMemory;
import com.capsule.dialogue.domain.ChatMessage;
import com.capsule.dialogue.dto.CharacterContent;
import com.capsule.dialogue.dto.ChatInput;
import com.capsule.dialogue.dto.ChatInput.Note;
import com.capsule.dialogue.dto.ChatLine;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * 메이트 대화 구조 (ADR 0037): 에피소드가 있는 캐릭터의 답장 프롬프트 조립. LLM을 부르지 않는 순수 함수만 둔다.
 * 답장 전에 도는 LLM은 없다(옛 구조는 FactPicker가 최대 1.5초): 기억은 로어북처럼 키워드로 코드가 고른다.
 * 고정 블록(mate.system: 정체성 · 장면 · 대하는 법 · 답 형식, 캐시) + 상황 카드(이번 턴의 사실, 매번 바뀜).
 * 카드는 지시가 아니라 내용이다 (ADR 0040): 기억 · 로어북 · 말투 예시 · 메이트가 꺼낼 얘기. 답을 재미있게 만드는 건 규칙이 아니라 소재다
 */
public final class MateScene {

    private MateScene() {}

    /** 원문으로 넘기는 이번 연결 대화 수 (운영 설정 history-lines가 더 크면 그 값) */
    // ponytail: 30줄을 넘는 앞부분은 잊는다. 긴 연결이 흔해지면 연결 안 중간 요약을 붙인다
    public static final int HISTORY = 30;

    /** 턴마다 상황 카드에 넣는 말투 예시 수 */
    public static final int SAMPLES = 5;

    public static final int PROFILE_MAX = 8;
    public static final int RECALL_MAX = 3;

    /** 턴마다 넣는 로어북 카드 수 (캐릭터 + 지금 장면) */
    public static final int LORE = 3;

    /** 메이트가 얘기를 먼저 꺼내는 간격: 사용자가 두 번째로 말할 때부터 이만큼마다 */
    static final int TALK_EVERY = 5;

    /** 고정 블록 변수: 옛 구조의 것 + 지금 장면 + 표정 목록(답의 '표정' 줄) */
    public static Map<String, String> systemVars(CharacterContent c, int stage, String nickname) {
        Map<String, String> vars = SceneChatPipeline.systemVars(c, stage, nickname);
        vars.put("episode", c.episode().prompt().strip());
        vars.put("format", format(c.expressions()));
        vars.remove("samples"); // 말투 예시는 상황 카드에서 턴마다 바꿔 넣는다 (고정 블록에 두면 캐시가 깨진다)
        return vars;
    }

    /**
     * 이번 턴의 말투 예시: 공통(지금 단계 묶음) + 지금 장면의 예시에서 SAMPLES개를 랜덤으로. 몇 개를 고정으로 보여 주면
     * 모델이 그 문장을 자석처럼 따라 해서(실제 키 테스트), 풀을 크게 두고 매번 다르게 보여 준다. 다른 장면의 예시는 섞지 않는다
     */
    static List<CharacterContent.Sample> samples(CharacterContent c, int stage) {
        List<CharacterContent.Sample> pool = new ArrayList<>(c.samplesFor(stage));
        if (c.episode() != null) pool.addAll(c.episode().samples());
        java.util.Collections.shuffle(pool);
        return pool.subList(0, Math.min(SAMPLES, pool.size()));
    }

    // --- 답 형식: 표정 · 지문 · 말 (2026-11-29). 지문은 대사 위에 보이고(제타처럼), 표정은 화면의 표정 키 ---
    // 예전 답의 속 · 행동 칸(ADR 0039)도 읽는다: 저장된 aside에 남아 있다

    public static final String SPOKEN = "말:";

    /** 답 형식 (답장 mate.system · 상태 반응 scene.reaction의 {{format}}): 표정 키 · 대사 위 지문 · 말 */
    public static String format(List<String> expressions) {
        return """
                # 답하는 형식
                세 줄로 쓴다.
                표정: %s 중 하나
                지문: 지금 이 순간을 소설처럼 짧게 서술한다. 동작 · 소리 · 시선 · 속마음 · 둘 사이의 공기. 네 생김새 · 표정 · 옷 · 배경은 화면이 보여 주니 쓰지 않는다
                말: 입으로 하는 말 (따옴표 없이)""".formatted(String.join(" · ", expressions));
    }

    private static final Pattern LABEL = Pattern.compile("^\\s*(속|행동|표정|지문|말)\\s*[:：]\\s*(.*)$");
    private static final Pattern NARRATION =
            Pattern.compile("(?ms)^\\s*지문\\s*[:：]\\s*(.*?)(?=^\\s*(?:속|행동|표정|말)\\s*[:：]|\\z)");
    private static final Pattern INLINE_NARRATION = Pattern.compile("\\*([^*\\n]{1,300})\\*");
    /** 스트리밍 중에 칸 이름이 다 오기 전 ("지", "표정", "말") */
    private static final Pattern PARTIAL_LABEL = Pattern.compile("(속|행|행동|표|표정|지|지문|말)\\s*");

    /**
     * @param narration 지문 (대사 위에 보임). 없으면 null
     * @param aside 대사 밖의 칸(표정 · 지문 줄, 다음 턴 프롬프트용). 없으면 null @param emotion 표정 줄. 없으면 null
     */
    public record Reply(String line, String narration, String aside, String emotion) {}

    /**
     * 모델 답을 칸으로 나눈다. '말:' 뒤가 대사, '지문:' 뒤가 지문(여러 줄이면 이어 붙임). '말:'이 없으면 칸 이름이 붙은 줄을 뺀
     * 나머지가 대사: 형식을 어겨도 표정 줄이 화면에 나가지 않게. 대사가 하나도 없으면(표정 · 지문만 오고 끊김) line은 빈 값:
     * 부르는 쪽이 대체 대사로 넘긴다 (칸 이름이 화면 · 음성으로 나가지 않게)
     */
    public static Reply parse(String raw) {
        List<String> aside = new ArrayList<>();
        List<String> spoken = new ArrayList<>();
        List<String> told = new ArrayList<>();
        List<String> loose = new ArrayList<>();
        String emotion = null;
        List<String> open = null; // 다음 줄을 이어 붙일 칸 (말 · 지문)
        for (String row : raw.strip().split("\\R")) {
            java.util.regex.Matcher m = LABEL.matcher(row);
            if (m.matches()) {
                String label = m.group(1);
                open = label.equals("말") ? spoken : label.equals("지문") ? told : null;
                if (open != null) open.add(m.group(2));
                else aside.add(label + ": " + m.group(2).strip());
                if (label.equals("표정")) emotion = m.group(2).strip();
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
                emotion);
    }

    private static String joined(List<String> rows) {
        return rows.stream().map(String::strip).filter(s -> !s.isEmpty()).collect(Collectors.joining(" "));
    }

    /** 지문 (명세 20 · 28 · 32 narration): 저장된 aside나 스트리밍 중인 답에서. 스트리밍 중이면 지금까지 온 만큼. 없으면 null */
    public static String narration(String text) {
        if (text == null) return null;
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
                    Pattern.compile("(?m)^\\s*(?:속|행동|표정|지문)\\s*[:：]").matcher(rest);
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

    // --- 그날의 분위기 (PRD 8, M-1~5 기본값) ---

    // TODO(judgment): M-1 · M-2 기분 종류 · 정하는 법. 임시: 연결마다 하나를 고정으로 뽑는다 (보통이 절반)
    static final List<String> MOODS = List.of("보통", "보통", "보통", "기분 좋음", "신남", "살짝 시무룩", "살짝 피곤함");

    /** 이번 연결의 기분: 연결 번호로 고른다(같은 연결 안에서는 같다). 연결 번호가 없으면(실험실) 보통 */
    static String mood(Long connectionId) {
        return connectionId == null
                ? MOODS.getFirst()
                : MOODS.get(Math.floorMod(Long.hashCode(connectionId * 31 + 7), MOODS.size()));
    }

    /** 사용자 말에 키워드가 하나라도 있는지. 공백 · 영문 대소문자는 가리지 않는다 (로어북 loreFor와 같은 규칙) */
    public static boolean hit(List<String> keys, String message) {
        if (message == null || message.isBlank()) return false;
        String said = message.replaceAll("\\s", "").toLowerCase();
        return keys.stream()
                .anyMatch(k ->
                        !k.isBlank() && said.contains(k.replaceAll("\\s", "").toLowerCase()));
    }

    /** 늘 알고 있는 것: PROFILE을 중요한 것부터 (같으면 최근 것부터) */
    public static List<Note> known(List<Note> notes) {
        return byImportance(notes.reversed().stream().filter(n -> CharacterMemory.PROFILE.equals(n.kind())));
    }

    /** 방금 말에 떠오른 기억: 키워드가 걸린 EVENT · THREAD */
    public static List<Note> recalled(List<Note> notes, String message) {
        return byImportance(notes.reversed().stream()
                        .filter(n -> !CharacterMemory.PROFILE.equals(n.kind()) && hit(n.keys(), message)))
                .stream()
                .limit(RECALL_MAX)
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
     * 이번에 메이트가 먼저 꺼낼 얘기 (없으면 null). 풀 = 오늘의 이야기 대목 + 지금 장면 · 공통 말할거리(이 단계에서 열린 것),
     * 연결마다 다른 순서로 하나씩 쓴다. 꺼내는 때: 사용자가 두 번째로 말할 때부터 TALK_EVERY턴마다, 그리고 대화가 끊길 때
     * (사용자 말이 "ㅇㅇ" · "ㅋㅋ"처럼 짧을 때). 연달아 꺼내지 않고, 사용자가 길게 털어놓는 턴에는 끼어들지 않는다.
     * 몇 번째인지는 저장하지 않고 이번 연결의 사용자 말을 다시 세어 구한다 (같은 턴은 늘 같은 값: 재시도해도 같다)
     */
    // ponytail: 연결 중에 단계가 오르거나 에피소드를 바꾸면 풀이 달라져 한 번 겹치거나 건너뛸 수 있다. 거슬리면 꺼낸 것을 저장한다
    static CharacterContent.Talk talk(CharacterContent c, ChatInput in, Long connectionId) {
        List<CharacterContent.Talk> pool = new ArrayList<>(c.episode().talks());
        pool.addAll(c.mate().talks());
        pool.removeIf(t -> t.from() > in.stage());
        java.util.Collections.shuffle(pool, new java.util.Random(connectionId == null ? 0 : connectionId));
        List<CharacterContent.Talk> story = c.mate().story();
        if (in.story() != null && in.story() < story.size()) pool.addFirst(story.get(in.story()));
        List<String> said = new ArrayList<>(in.history().stream()
                .filter(l -> ChatMessage.USER.equals(l.sender()))
                .map(ChatLine::content)
                .toList());
        said.add(in.userMessage());
        int fired = 0;
        boolean now = false;
        for (int t = 0; t < said.size(); t++) {
            String s = said.get(t) == null ? "" : said.get(t).strip();
            now = t > 0
                    && !now
                    && s.length() < LONG
                    && (t % TALK_EVERY == 1 || QUIET.matcher(s).matches());
            if (now && t < said.size() - 1) fired++;
        }
        return now && fired < pool.size() ? pool.get(fired) : null;
    }

    /** 이만큼 길게 말하면 털어놓는 중이다 */
    static final int LONG = 60;

    /** 대화가 끊기는 말: 세 글자 이하이거나 자음 · 모음 · 문장부호뿐 ("ㅇㅇ", "ㅋㅋㅋㅋ", "그래", "…") */
    private static final Pattern QUIET = Pattern.compile(".{0,3}|[ㄱ-ㅎㅏ-ㅣ\\s.…~!?]+");

    /**
     * 말 걸기(IDLE) 반응에서 메이트가 먼저 꺼낼 얘기: 지금 장면 · 공통 말할거리 중 이 단계에서 열린 것 하나를 랜덤으로. 없으면 null
     */
    // ponytail: 랜덤이라 한 연결에서 같은 얘기를 또 꺼낼 수 있다. 거슬리면 연결마다 꺼낸 것을 저장한다
    static String idleTalk(CharacterContent c, int stage) {
        if (c.episode() == null) return null;
        List<CharacterContent.Talk> pool = new ArrayList<>(c.episode().talks());
        pool.addAll(c.mate().talks());
        pool.removeIf(t -> t.from() > stage || t.title() == null);
        if (pool.isEmpty()) return null;
        CharacterContent.Talk t =
                pool.get(java.util.concurrent.ThreadLocalRandom.current().nextInt(pool.size()));
        StringBuilder s = new StringBuilder("이번 말: 한동안 조용해서 네가 먼저 말을 건다. 꺼낼 얘기: ")
                .append(t.title().strip());
        if (t.notes() != null && !t.notes().isBlank())
            s.append(" — ").append(t.notes().strip());
        if (t.line() != null && !t.line().isBlank())
            s.append(" (이런 결로: \"").append(t.line().strip()).append("\")");
        return s.toString();
    }

    private static String talkLine(CharacterContent.Talk t) {
        StringBuilder s = new StringBuilder("이번에 네가 꺼낼 얘기: ")
                .append(t.title() == null ? "" : t.title().strip());
        if (t.notes() != null && !t.notes().isBlank())
            s.append(" — ").append(t.notes().strip());
        if (t.line() != null && !t.line().isBlank())
            s.append(" (이런 결로: \"").append(t.line().strip()).append("\")");
        return s.append(". 상대 말에 먼저 답한 뒤 꺼낸다. 흐름에 안 맞으면 넘긴다.").toString();
    }

    /** 이번 턴의 사실 + 메이트가 꺼낼 얘기 (맨 끝). connectionId는 오늘 기분 · 말할거리 순서를 고르는 데만 */
    public static String card(CharacterContent c, ChatInput in, String today, Long connectionId) {
        List<ChatLine> history = in.history();
        int turn = SceneChatPipeline.userTurns(history);
        String said = in.userMessage();
        List<String> L = new ArrayList<>();
        L.add("<상황>");
        // 실제 날짜 · 요일은 넣지 않는다: 날짜 셈에만 쓰라고 해도 평일 방과 후 장면에서 "오늘 토요일"이 나왔다 (E-8, 2026-11-28 실제 키)
        String mood = mood(connectionId);
        L.add("상대: " + PromptVars.name(in.nickname())
                + (mood.equals(MOODS.getFirst()) ? "" : " / 오늘 네 기분: " + mood + " (이유는 지어내지 않고 말투에 살짝만)"));
        // 근황은 첫 대화나 하루를 물어볼 때만: 매 턴 넣으면 묻지 않아도 매번 꺼낸다 (2026-11-06 품질 테스트)
        if (today != null && (turn == 0 || hit(List.of("오늘", "뭐 했", "뭐 하", "뭐해", "하루"), said)))
            L.add(c.speaker() + " 오늘: " + today + " (네 하루다. 물어보면 꺼낸다)");
        section(L, "네가 아는 이 사람", known(in.notes()));
        List<Note> threads = threads(in.notes(), turn == 0);
        if (!threads.isEmpty()) {
            section(L, "지난번에 하다 만 이야기 (어떻게 됐는지 오늘 한 번 슬쩍 묻는다)", threads);
        }
        List<Note> recalled = recalled(in.notes(), said).stream()
                .filter(n -> !threads.contains(n))
                .toList();
        section(L, "방금 말에 떠오른 기억 (아는 사람답게 슬쩍. 단정하지 않는다)", recalled);
        // 로어북: 상대의 말(바로 앞 말 · 방금 말)과 이번에 꺼낼 얘기에서 찾는다. 고백 뒤에 "장난 아닌데"가 와도 카드가 한 턴 더 남는다.
        // 메이트 자신의 답에서는 찾지 않는다: 자기가 "딸기우유"라고 하면 다음 턴에 그 카드가 다시 들어와 같은 소품을 되풀이했다
        // (2026-11-28 품질 테스트 184턴: 설정 카드가 걸린 78번 중 76번이 자기 앞 답, 상대 말은 2번)
        CharacterContent.Talk talk = talk(c, in, connectionId);
        List<CharacterContent.Lore> lore = c.loreFor(
                PromptVars.tail(history, 2).stream()
                                .filter(l -> ChatMessage.USER.equals(l.sender()))
                                .map(ChatLine::content)
                                .collect(Collectors.joining(" "))
                        + " " + said + (talk == null || talk.title() == null ? "" : " " + talk.title()),
                LORE);
        if (!lore.isEmpty())
            L.add("<방금 나온 얘기에 대해 (네가 아는 것 · 네가 하는 식)>\n"
                    + lore.stream()
                            .map(l -> "- " + l.title() + ": " + l.text().strip())
                            .collect(Collectors.joining("\n")));
        if (in.summary() != null && !in.summary().isBlank()) L.add("<지난 만남들 (최근 것이 아래)>\n" + in.summary());
        List<CharacterContent.Sample> samples = samples(c, in.stage());
        if (!samples.isEmpty())
            L.add("<말투 예시 (결만 본다)>\n"
                    + samples.stream()
                            .map(s -> (s.user().startsWith("상황:") ? s.user() : "사용자: " + s.user()) + " / " + c.speaker()
                                    + ": " + PromptVars.named(s.reply(), in.nickname()))
                            .collect(Collectors.joining("\n")));
        List<String> dialogues = c.episode().dialogues();
        if (!dialogues.isEmpty())
            L.add("<이 장면의 대화 예시 (결만 본다)>\n"
                    + PromptVars.named(
                            dialogues
                                    .get(java.util.concurrent.ThreadLocalRandom.current()
                                            .nextInt(dialogues.size()))
                                    .strip(),
                            in.nickname()));
        // 길이 · 피할 것 같은 지시는 넣지 않는다: 제약이 쌓이면 답이 평균으로 수렴한다 (2026-11-29). 카드는 소재만
        if (talk != null) L.add(talkLine(talk));
        L.add("</상황>");
        return String.join("\n", L);
    }

    /**
     * 품질 테스트용: card가 이번 턴에 넣은 소재 이름. 설정 카드는 "설정: 제목", 꺼낼 얘기는 "꺼낼 얘기: 제목",
     * 그 밖의 칸은 칸 이름 (근황 · 아는 사람 · 하다 만 이야기 · 떠오른 기억 · 지난 만남). 말투 · 대화 예시는 늘 들어가서 뺀다
     */
    public static List<String> materials(String card) {
        if (card == null) return List.of();
        List<String> out = new ArrayList<>();
        String section = "";
        for (String line : card.split("\n")) {
            if (line.startsWith("<") && line.endsWith(">")) {
                section = line;
                if (line.startsWith("<네가 아는")) out.add("아는 사람");
                else if (line.startsWith("<지난번에 하다 만")) out.add("하다 만 이야기");
                else if (line.startsWith("<방금 말에 떠오른")) out.add("떠오른 기억");
                else if (line.startsWith("<지난 만남")) out.add("지난 만남");
            } else if (line.contains(" 오늘: ") && line.endsWith("(네 하루다. 물어보면 꺼낸다)")) out.add("근황");
            else if (line.startsWith("이번에 네가 꺼낼 얘기: "))
                out.add("꺼낼 얘기: "
                        + line.substring("이번에 네가 꺼낼 얘기: ".length())
                                .split(" — |\\. 상대 말에|\\(이런 결로")[0]
                                .strip());
            else if (section.startsWith("<방금 나온 얘기에 대해") && line.startsWith("- ") && line.contains(":"))
                out.add("설정: " + line.substring(2, line.indexOf(':')).strip());
        }
        return out;
    }

    private static void section(List<String> L, String title, List<Note> notes) {
        if (notes.isEmpty()) return;
        L.add("<" + title + ">\n- " + notes.stream().map(Note::content).collect(Collectors.joining("\n- ")));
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
