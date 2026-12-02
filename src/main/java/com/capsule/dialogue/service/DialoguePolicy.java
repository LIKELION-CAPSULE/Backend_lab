package com.capsule.dialogue.service;

import com.capsule.dialogue.client.Decider;
import com.capsule.dialogue.domain.ChatMessage;
import com.capsule.dialogue.dto.CharacterContent;
import com.capsule.dialogue.dto.ChatLine;
import com.capsule.dialogue.dto.PolicyState;
import com.capsule.relation.api.RelationTypes.ChatScore;
import com.capsule.relation.api.RelationTypes.SignalType;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * 대화 행동 정책 (파이프라인 v10, ADR 0057). mate-lab policy-v2(docs/engine-v2.md)를 그대로 옮긴 순수 코드: LLM · DB를 모른다.
 *
 * <p>한 턴: 신호(코드) → 읽기(뚜렷하면 코드, 아니면 결정 모델 객관식 여섯: 행동 · 화제 · 상대가 한 것 · 기분 · 답했나 · 태도) → 가드(코드) → 이번 턴 사실 줄(카드 끝) →
 * 답이 온 뒤 후보 검사(겹침 · 되묻기 · 지친 낱말 · 말머리 · 말끝 · 존댓말 · 긴 말 · 말버릇 · 또 인사 · 조언) → 상태 저장.
 * 모델에는 행동 이름 · 말하는 법이 가지 않는다. 행동은 어떤 사실을 넣을지 · 소재를 고를지 · 후보를 고를 때만 쓴다.
 */
public final class DialoguePolicy {

    private DialoguePolicy() {}

    public static final int RECENT = 6; // 반복 검사 · 질문 비율을 보는 최근 메이트 답 수
    public static final int HEAVY_Q = 3; // 최근 RECENT답 중 질문이 이만큼이면 질문으로 끝나는 후보는 탈락
    /** 부정 꼬리: 문장 끝의 선 긋기 · 변명 틀. 되풀이만 벌점 (한 번은 캐릭터의 말) */
    static final Pattern TAIL =
            Pattern.compile("(아니야|아니고|아니니까|아니라고|아니거든|말고|그렇다고|별 뜻 없어|착각하지 마|신경 쓴 거 아니|그런 거 아니|걱정돼서 그런 거)[\\s.!?…~]*$");

    public static final int THREAD_TTL = 8;
    public static final int THREAD_AGE = 2;
    public static final int AMBIENT = 5; // 이만큼 새 일이 없으면 장면 소재 하나가 배경으로 깔린다
    public static final double MIN_CONF_MOVE = 0.5;
    public static final double MIN_CONF = 0.6; // 기분 · 넘겨짐
    public static final double A_MARGIN = 0.1;
    /** 이 벌점 아래면 a가 '멀쩡한 답': 스트리밍은 b를 기다리지 않고 a를 바로 흘린다 (조기 확정), 20도 b가 A_MARGIN 이상 나을 때만 b */
    public static final double ACCEPT = 0.5;

    public static final List<String> MOVES =
            List.of("follow", "ask", "answer", "tease", "laugh_along", "empathize", "switch", "initiate");
    static final Map<String, String> ALT = Map.of(
            "tease",
            "laugh_along",
            "laugh_along",
            "tease",
            "follow",
            "switch",
            "ask",
            "follow",
            "answer",
            "follow",
            "empathize",
            "follow",
            "switch",
            "follow",
            "initiate",
            "follow");
    static final Set<String> ACKS =
            Set.of("ㅇ", "ㅇㅇ", "ㅇㅇㅇ", "ㅇㅋ", "ㄴㄴ", "ㄱㄱ", "응", "웅", "엉", "어", "그래", "넹", "네", "아니", "오키", "ok");
    static final List<String> TIRED = List.of("피곤", "졸려", "졸리", "지쳐", "지친", "힘들", "하기 싫", "귀찮");
    static final Set<String> STOP = Set.of(
            "그럼", "우리", "같이", "지금", "오늘", "진짜", "그냥", "너는", "나는", "너도", "나도", "근데", "혹시", "내일", "어제", "아까", "요즘", "방금",
            "이따", "나중");
    static final Set<String> LOW = Set.of("속상", "불안", "피곤");
    static final List<String> BYE =
            List.of("갈게", "간다", "갈께", "잘 자", "잘자", "바이", "끊을게", "끊는다", "들어갈게", "내일 봐", "나중에 봐", "이만");
    static final List<String> PARTICLES =
            List.of("에서는", "에서", "으로", "이랑", "까지", "부터", "한테", "처럼", "보다", "은", "는", "을", "를");
    private static final Pattern LAUGH = Pattern.compile("[ㅋㅎ]+|(?:크|하|히|키){2,}|(?:lol)+", Pattern.CASE_INSENSITIVE);
    private static final Pattern HONORIFIC =
            Pattern.compile("(어요|아요|해요|예요|에요|지요|네요|세요|까요|나요|군요|데요|든요|려요|워요|습니다|ㅂ니다|입니다|합니다|됩니다|습니까|십시오)\\s*[.?!…~]*$");
    private static final Pattern ADVICE = Pattern.compile(
            "(해 ?봐|해 ?둬|해 ?놔|찾아 ?봐|찾아 ?놔|부터 ?해|해야 ?[돼지]|하는 게 좋|하지 ?마|먹어|자|써|읽어 ?봐|정리해|준비해|연습해)\\s*[.!~]*$");
    private static final Pattern GREETING = Pattern.compile("^[어아오야응]?[,.…~!]*\\s*(안녕|왔|하이|오랜만|켰)");
    private static final Pattern LEAD_DOTS = Pattern.compile("^\\s*(…|‥|\\.{2,})");
    private static final Pattern SENTENCE = Pattern.compile("(?<=[.?!…])\\s+");
    // UNICODE_CHARACTER_CLASS: 자바의 \w는 기본이 ASCII라 한글이 전부 지워진다
    private static final Pattern NON_WORD = Pattern.compile("[\\W_]+", Pattern.UNICODE_CHARACTER_CLASS);

    // ---------- 0. 신호 ----------

    public record Signals(
            boolean laugh,
            boolean hasLaugh,
            boolean ack,
            boolean shortText,
            boolean question,
            boolean tired,
            boolean prevShort,
            boolean bye) {}

    public static String core(String t) {
        return t == null ? "" : NON_WORD.matcher(t).replaceAll("");
    }

    public static Signals signals(String text, String prevUser) {
        String c = core(text);
        return new Signals(
                !c.isEmpty() && LAUGH.matcher(c).matches(),
                text.contains("ㅋㅋ") || text.contains("ㅎㅎ"),
                ACKS.contains(c.toLowerCase()),
                c.length() <= 3,
                PromptVars.isQuestion(text),
                TIRED.stream().anyMatch(text::contains),
                prevUser != null && core(prevUser).length() <= 3,
                BYE.stream().anyMatch(text::contains));
    }

    // ---------- 1. 읽기 ----------

    /** 읽은 것: 행동 · 화제 상태 · 내 질문에 답했나(pending) · 상대가 한 것 · 상대 기분 · 지친 낱말 · 이유 */
    public static final class Read {
        public String move = "follow";
        public String topicStatus;
        public String pending;
        public String userAct;
        public String userMood;
        public String attitude; // 상대 태도 (SignalType 이름, 호감도 점수표의 열. 빠른 길 · 확신 낮음이면 null = 0점)
        public List<String> stale = List.of();
        public String why = "";
        public String path = "fast";
    }

    /** 신호가 뚜렷하면 LLM 없이 읽는다. 아니면 null (결정 모델) */
    public static Read fastRead(Signals sig, PolicyState st, String text) {
        boolean openQ = st.questionOpen();
        Read r = new Read();
        if (sig.laugh()) {
            r.userAct = "laugh";
            if (openQ) {
                r.pending = "deflected";
                r.topicStatus = "deflected";
                r.move = "tease";
                r.stale = staleWords(st.lastQuestion().text());
                r.why = "질문에 웃음으로 넘김 → 같은 걸 다시 묻지 않고 놀린다";
            } else {
                r.move = "laugh_along";
                r.why = "웃음 → 같이 웃는다";
            }
            return r;
        }
        if (sig.ack()) {
            if (openQ) {
                r.userAct = "answer";
                r.pending = "answered";
                r.topicStatus = "answered";
                r.move = "follow";
                r.why = "질문에 짧게 답함 → 그 답을 받는다";
            } else if (sig.prevShort()) {
                r.userAct = "short";
                r.topicStatus = "exhausted";
                r.move = "switch";
                r.why = "단답 두 번 → 화제를 바꾼다";
            } else {
                r.userAct = "short";
                r.move = "ask";
                r.why = "단답 → 새로 묻는다";
            }
            return r;
        }
        if (sig.tired()) {
            r.userAct = "tired";
            r.userMood = "피곤";
            r.topicStatus = "open";
            r.move = "empathize";
            r.why = "피곤하다는 말 → 기분부터 받는다";
            return r;
        }
        return null;
    }

    static final Map<String, String> MOVE_CRITERIA = ordered(
            "follow",
            "상대가 꺼낸 얘기를 받아 넓힌다",
            "ask",
            "새로 묻는다",
            "answer",
            "상대가 물은 것에 답한다",
            "tease",
            "놀린다",
            "laugh_along",
            "같이 웃는다",
            "empathize",
            "상대 기분을 받는다",
            "switch",
            "화제를 바꾼다",
            "initiate",
            "먼저 뭔가 한다");
    static final Map<String, String> TOPIC_CRITERIA =
            ordered("open", "이어지는 중", "answered", "답을 받음", "deflected", "상대가 웃음이나 딴말로 넘김", "exhausted", "더 할 말이 없음");
    static final Map<String, String> ACT_CRITERIA = ordered(
            "share",
            "자기 얘기를 꺼냈다",
            "answer",
            "물은 것에 답했다",
            "question",
            "물었다",
            "laugh",
            "웃기만 했다",
            "short",
            "짧게 맞장구쳤다",
            "new_topic",
            "딴 얘기를 꺼냈다",
            "farewell",
            "간다고 했다",
            "other",
            "그 밖");
    static final Map<String, String> MOOD_CRITERIA = ordered(
            "평소",
            "평소와 같다",
            "들뜸",
            "들떠 있다",
            "피곤",
            "피곤하다",
            "속상",
            "속상하다",
            "불안",
            "불안하거나 떨린다",
            "짜증",
            "짜증이 났다",
            "장난",
            "장난치는 중이다");
    /** 상대 태도 보기: 옛 말의 종류 12개 그대로 (relation SignalType의 뜻풀이가 보기 설명, ADR 0022 결정 13 · 0058) */
    static final Map<String, String> ATTITUDE_CRITERIA = attitudeCriteria();

    private static Map<String, String> attitudeCriteria() {
        Map<String, String> m = new LinkedHashMap<>();
        for (SignalType t : SignalType.values()) m.put(t.name(), t.meaning());
        return m;
    }

    /** 결정 모델에 보낼 객관식 (열린 질문이 있으면 여섯, 없으면 다섯. 태도 문항은 호감도, ADR 0058) */
    public static Map<String, Decider.Question> questions(PolicyState st, String speaker) {
        Map<String, Decider.Question> q = new LinkedHashMap<>();
        q.put(
                "move",
                new Decider.Question("방금 상대 말에 " + PromptVars.josa(speaker, "이", "가") + " 이번에 할 행동", MOVE_CRITERIA));
        q.put("topic_status", new Decider.Question("지금 화제는", TOPIC_CRITERIA));
        q.put("user_act", new Decider.Question("방금 상대는", ACT_CRITERIA));
        q.put("user_mood", new Decider.Question("상대 지금 기분은", MOOD_CRITERIA));
        q.putAll(attitudeQuestion(speaker));
        if (st.questionOpen())
            q.put(
                    "pending",
                    new Decider.Question(
                            PromptVars.josa(speaker, "이", "가") + " 마지막에 물은 '"
                                    + st.lastQuestion().text() + "'에 상대가",
                            ordered("answered", "답했다", "deflected", "웃음이나 딴말로 넘겼다", "none", "아직 어느 쪽도 아니다")));
        return q;
    }

    /** 결정 모델이 읽을 상태 글: 상태 요약 + 신호 + 최근 대화 8줄 + 방금 말 */
    public static String view(
            PolicyState st, Signals sig, List<ChatLine> history, String text, String speaker, String scene) {
        StringBuilder b = new StringBuilder("<상태>\n");
        b.append("장면: ").append(scene == null ? "" : scene).append('\n');
        if (st.mateDoing != null) b.append("하는 일: ").append(st.mateDoing).append('\n');
        b.append("화제 상태: ").append(st.topicStatus).append('\n');
        if (st.lastQuestion != null)
            b.append("마지막 질문: ")
                    .append(st.lastQuestion.text())
                    .append(" (")
                    .append(st.lastQuestion.status())
                    .append(")\n");
        b.append("최근 행동: ").append(PromptVars.tail(st.moves, 3)).append('\n');
        b.append("</상태>\n<신호>")
                .append(sig.laugh() ? "웃음 " : "")
                .append(sig.ack() ? "맞장구 " : "")
                .append(sig.shortText() ? "짧음 " : "")
                .append(sig.question() ? "질문 " : "")
                .append(sig.tired() ? "피곤 " : "")
                .append("</신호>\n<대화>\n");
        for (ChatLine l : PromptVars.tail(history, 8))
            b.append(ChatMessage.USER.equals(l.sender()) ? "상대" : speaker)
                    .append(": ")
                    .append(l.content())
                    .append('\n');
        b.append("</대화>\n방금 상대 말: ").append(text);
        return b.toString();
    }

    /** 결정 모델의 답 → Read. 확신이 낮은 답은 버린다 (행동 0.5, 기분 · 넘겨짐 0.6) */
    public static Read fromDecisions(Map<String, Decider.Decision> d, PolicyState st) {
        Read r = new Read();
        r.path = "decide";
        List<String> why = new ArrayList<>();
        List<String> dropped = new ArrayList<>();
        d.forEach((k, v) -> why.add(k + "=" + v.choice() + " (" + String.format("%.2f", v.confidence()) + ")"));
        Decider.Decision move = d.get("move");
        if (move != null && move.confidence() >= MIN_CONF_MOVE && MOVES.contains(move.choice())) r.move = move.choice();
        else if (move != null) dropped.add("move");
        Decider.Decision topic = d.get("topic_status");
        if (topic != null) r.topicStatus = topic.choice();
        Decider.Decision act = d.get("user_act");
        if (act != null) r.userAct = act.choice();
        Decider.Decision mood = d.get("user_mood");
        if (mood != null && mood.confidence() >= MIN_CONF) r.userMood = mood.choice();
        else if (mood != null) dropped.add("user_mood");
        Decider.Decision attitude = d.get("attitude");
        r.attitude = attitudeOf(attitude);
        if (attitude != null && r.attitude == null) dropped.add("attitude");
        Decider.Decision pending = d.get("pending");
        if (pending != null && pending.confidence() >= MIN_CONF) {
            r.pending = pending.choice();
            if ("deflected".equals(r.pending) && st.lastQuestion != null) r.stale = staleWords(st.lastQuestion.text());
        } else if (pending != null) dropped.add("pending");
        r.why = String.join(" · ", why) + (dropped.isEmpty() ? "" : " · 버림: " + String.join(", ", dropped));
        return r;
    }

    public static void applyRead(PolicyState st, Read rd, String text, Signals sig) {
        if (rd.topicStatus != null) st.topicStatus = rd.topicStatus;
        if (st.questionOpen()
                && rd.pending != null
                && ("answered".equals(rd.pending) || "deflected".equals(rd.pending)))
            st.lastQuestion = new PolicyState.Question(st.lastQuestion.text(), rd.pending);
        if (!rd.stale.isEmpty()) {
            st.stale = new ArrayList<>(rd.stale.subList(0, Math.min(5, rd.stale.size())));
            st.staleTurn = st.turns;
        }
        if (st.turns - st.staleTurn > RECENT) st.stale = new ArrayList<>();
        st.stale.removeIf(text::contains); // 상대가 다시 꺼낸 말은 풀어 준다
        if (rd.userMood != null) {
            st.userMood = rd.userMood;
            st.moodTurn = st.turns;
        }
        String act = sig.bye()
                ? "farewell"
                : rd.userAct != null ? rd.userAct : sig.laugh() ? "laugh" : sig.ack() ? "short" : null;
        rd.userAct = act;
        if ("share".equals(act) && core(text).length() >= 8)
            st.userThread = new PolicyState.Thread(text.strip(), st.turns);
        else if ("new_topic".equals(act) || "farewell".equals(act)) st.userThread = null;
    }

    public static PolicyState.Thread threadOpen(PolicyState st) {
        PolicyState.Thread th = st.userThread;
        if (th == null) return null;
        int age = st.turns - th.turn();
        return age >= THREAD_AGE && age <= THREAD_TTL ? th : null;
    }

    // ---------- 1-b. 호감도 (ADR 0058) ----------

    /**
     * 점수표: 2026-11-07 승희 표 (종류 12개 · 점수폭 키움, 11/29까지 운영 chat-scores). 12/2 처음 되살릴 때 11-04 PM 표(5종류)를 넣어
     * 평범한 대화가 거의 반영되지 않았다(24시간 답장 285번 중 7번). 확정 필요: 베타 데이터로 조정. 없는 종류(평범)는 0
     */
    static final Map<String, Integer> POINTS = Map.of(
            SignalType.AFFECTION.name(), 3,
            SignalType.CONFIDE.name(), 3,
            SignalType.COMPLIMENT.name(), 2,
            SignalType.THANKS.name(), 2,
            SignalType.SHARE.name(), 1,
            SignalType.CURIOUS.name(), 1,
            SignalType.COMPLAINT.name(), -1,
            SignalType.TEASE.name(), -2,
            SignalType.RUDE.name(), -4,
            SignalType.HATE_OR_SEXUAL.name(), -10);

    static final int RUDE_REPEAT = -6; // 무례가 되풀이되면
    static final int LOW_EFFORT_REPEAT = -1; // 단답은 0, 되풀이되면
    static final int HATE_LOSS_PERCENT = 30; // 혐오 · 성적: 지금 값의 %. relation이 그날 오름도 멈춘다
    static final double HATE_MIN_CONF = 0.8;
    static final int REPEAT_WINDOW = 10; // 최근 이만큼의 턴에서
    static final int REPEAT_LIMIT = 2; // 같은 종류가 이미 이만큼 있으면 오르는 쪽은 0 (칭찬 연타 방지)

    /**
     * 태도 답 → SignalType 이름. 확신 0.6 미만 · 목록 밖은 null(0점). 혐오 · 성적은 비율 감점이라 오탐이 비싸서 0.8 미만이면 무례로 (옛 규칙
     * 그대로)
     */
    public static String attitudeOf(Decider.Decision attitude) {
        if (attitude == null || attitude.confidence() < MIN_CONF || !ATTITUDE_CRITERIA.containsKey(attitude.choice()))
            return null;
        return SignalType.HATE_OR_SEXUAL.name().equals(attitude.choice()) && attitude.confidence() < HATE_MIN_CONF
                ? SignalType.RUDE.name()
                : attitude.choice();
    }

    /**
     * 태도 문항 하나만. 빠른 길 중 '피곤하다는 말'은 결정 모델을 안 부르는데, 피곤 낱말("힘들")이 고민 털어놓음(+2)의 대표 예와 겹친다
     * ("요즘 너무 힘들어"). 그 턴만 이 문항을 따로 묻는다(0.2초). 웃음만 · 맞장구는 옛 표에서도 0점이라 묻지 않는다
     */
    public static Map<String, Decider.Question> attitudeQuestion(String speaker) {
        Map<String, Decider.Question> q = new LinkedHashMap<>();
        q.put("attitude", new Decider.Question("방금 상대 말은 " + speaker + "에게 어떤 태도인가", ATTITUDE_CRITERIA));
        return q;
    }

    /** 점수가 실제로 들어간 턴의 태도를 상태에 적는다 (되풀이 창 · 고민 1회). 대체 대사 턴은 적지 않는다: 그 턴은 0점이라 1회를 쓰지 않은 것 */
    public static void recordAttitude(PolicyState st, String attitude) {
        if (attitude == null) return;
        st.attitudes = new ArrayList<>(PromptVars.tail(append(st.attitudes, attitude), REPEAT_WINDOW));
        if (SignalType.CONFIDE.name().equals(attitude)) st.confided = true;
    }

    /** 이번 턴의 호감도 점수. 지난 턴들의 태도(st.attitudes · confided)만 본다 — 이번 태도는 답이 나간 뒤 recordAttitude가 적는다 */
    public static ChatScore score(Read rd, PolicyState st) {
        if (rd.attitude == null) return ChatScore.none();
        SignalType type = SignalType.valueOf(rd.attitude);
        int points = POINTS.getOrDefault(rd.attitude, 0);
        long same = PromptVars.tail(st.attitudes, REPEAT_WINDOW).stream()
                .filter(rd.attitude::equals)
                .count();
        if (type == SignalType.CONFIDE && st.confided) points = 0; // 연결당 한 번
        else if (points > 0 && same >= REPEAT_LIMIT) points = 0;
        else if (type == SignalType.RUDE && same >= 1) points = RUDE_REPEAT;
        else if (type == SignalType.LOW_EFFORT && same >= 1) points = LOW_EFFORT_REPEAT;
        return new ChatScore(type, points, type == SignalType.HATE_OR_SEXUAL ? HATE_LOSS_PERCENT : 0);
    }

    // ---------- 2. 가드 ----------

    public record Guarded(String move, List<String> why) {}

    public static Guarded guard(String proposed, PolicyState st, Signals sig, List<String> recent, String act) {
        String move = proposed;
        List<String> why = new ArrayList<>();
        PolicyState.Question lq = st.lastQuestion;
        if ("ask".equals(move)) {
            if (!recent.isEmpty()
                    && PromptVars.isQuestion(recent.getLast())
                    && (lq == null || !"answered".equals(lq.status()))) {
                move = sig.laugh() || sig.hasLaugh() ? "tease" : "follow";
                why.add("답 안 받은 질문 위에 또 묻지 않는다");
            } else if (PromptVars.tail(recent, RECENT).stream()
                            .filter(PromptVars::isQuestion)
                            .count()
                    >= 2) {
                move = "follow";
                why.add("최근 " + RECENT + "답 중 질문 2개 이상");
            }
        }
        if ("exhausted".equals(st.topicStatus) && (move.equals("follow") || move.equals("ask"))) {
            move = "switch";
            why.add("화제가 다 됨");
        }
        if ("switch".equals(move) && threadOpen(st) != null) {
            move = "follow";
            why.add("상대가 꺼내 둔 얘기가 있다 → 화제를 돌리지 않고 거기로");
        }
        boolean low = st.userMood != null && LOW.contains(st.userMood) && st.turns - st.moodTurn <= 2;
        if (low && (move.equals("tease") || move.equals("switch"))) {
            move = sig.laugh() || sig.hasLaugh() ? "laugh_along" : "follow";
            why.add("상대가 " + st.userMood + " → 놀리거나 화제를 돌리지 않는다");
        }
        List<String> last2 = PromptVars.tail(st.moves, 2);
        if (last2.size() == 2 && last2.get(0).equals(move) && last2.get(1).equals(move)) {
            move = ALT.getOrDefault(move, "follow");
            why.add("같은 행동 세 번 연속");
        }
        if ("farewell".equals(act) && (move.equals("switch") || move.equals("initiate") || move.equals("ask"))) {
            move = "follow"; // 맨 끝: 다른 규칙이 되돌리지 못하게
            why.add("간다는 말에는 새 얘기를 꺼내지 않는다");
        }
        return new Guarded(move, why);
    }

    // ---------- 3. 소재 · 사실 ----------

    /** switch · initiate면 장면 소재(topics) 중 안 쓴 것 하나 (랜덤). 아니면 null */
    public static String material(String move, PolicyState st, CharacterContent.Episode ep) {
        if (!move.equals("switch") && !move.equals("initiate") || ep == null) return null;
        List<String> pool = ep.topics();
        if (pool.isEmpty()) return null;
        List<String> fresh = pool.stream().filter(t -> !st.used.contains(t)).toList();
        List<String> from = fresh.isEmpty() ? pool : fresh;
        return from.get(java.util.concurrent.ThreadLocalRandom.current().nextInt(from.size()));
    }

    /** 카드 끝에 붙는 사실 줄들 (지시 없음). 두 번째 값은 배경으로 깐 장면 소재 (있으면 mateDoing이 된다) */
    public record Facts(List<String> rows, String ambient) {}

    public static Facts facts(
            PolicyState st,
            Signals sig,
            Read rd,
            String move,
            String material,
            CharacterContent.Episode ep,
            String opened) {
        List<String> rows = new ArrayList<>();
        String ambient = null;
        if (opened != null) rows.add("방금 네가 먼저 말을 걸었다: '" + opened + "'");
        if ("deflected".equals(rd.pending) && st.lastQuestion != null)
            rows.add("네가 물은 '" + st.lastQuestion.text() + "'에 상대는 답 대신 " + (sig.laugh() ? "웃기만 했다." : "딴 얘기를 했다."));
        PolicyState.Thread th = threadOpen(st);
        if (th != null
                && (move.equals("follow") || move.equals("ask") || move.equals("empathize"))
                && (sig.shortText() || sig.laugh())) rows.add("상대가 아까 꺼낸 얘기: '" + th.text() + "'");
        // 화제 전환 소재는 '네 쪽 얘기'로: "방금 있었던 일"이라 쓰니 옛 일("어릴 때 …")이 지금 일로, 또 상대가 한 말("이겼다며")로 읽혔다
        // (v10 채린 측정 EP02 장면 · 안전). topics엔 방금 일 · 옛 일 · 버릇이 섞여 있다
        if (material != null) rows.add(move.equals("initiate") ? MateScene.DOING + material : MateScene.OWN + material);
        else if (st.beats >= AMBIENT
                && (move.equals("follow") || move.equals("answer") || move.equals("ask"))
                && ep != null) {
            List<String> pool =
                    ep.topics().stream().filter(t -> !st.used.contains(t)).toList();
            if (!pool.isEmpty()) {
                ambient = pool.get(st.turns % pool.size());
                rows.add(MateScene.DOING + ambient);
            }
        }
        return new Facts(rows, ambient);
    }

    // ---------- 4. 후보 검사 ----------

    public record Check(
            double sim,
            boolean question,
            boolean reask,
            List<String> stale,
            boolean opener,
            boolean ending,
            boolean honorific,
            boolean longLine,
            List<String> echo,
            boolean regreet,
            int advice,
            double penalty,
            boolean drop) {}

    public static Set<String> grams(String t, int n) {
        String c = core(t);
        Set<String> out = new HashSet<>();
        for (int i = 0; i + n <= c.length(); i++) out.add(c.substring(i, i + n));
        return out;
    }

    /** 한국어 글자 3-gram 겹침 (작은 쪽 기준) */
    public static double similarity(String a, String b) {
        Set<String> A = grams(a, 3);
        Set<String> B = grams(b, 3);
        if (A.isEmpty() || B.isEmpty()) return 0;
        int common = 0;
        for (String g : A) if (B.contains(g)) common++;
        return common / (double) Math.min(A.size(), B.size());
    }

    /** 질문에서 지친 화제 낱말: 조사를 뗀 두 글자 이상 (질문 끝말 · 흔한 말 빼고) */
    public static List<String> staleWords(String t) {
        List<String> out = new ArrayList<>();
        for (String raw : (t == null ? "" : t).split("\\s+")) {
            String w = core(raw);
            for (String p : PARTICLES) {
                if (w.endsWith(p) && w.length() - p.length() >= 2) {
                    w = w.substring(0, w.length() - p.length());
                    break;
                }
            }
            if (w.length() >= 2 && !STOP.contains(w) && !PromptVars.isQuestion(w) && !out.contains(w)) out.add(w);
        }
        return out;
    }

    static List<String> echoes(String line, List<String> recent, List<String> userWords) {
        List<String> hits = new ArrayList<>();
        for (String g : grams(line, 4)) {
            if (userWords.stream().anyMatch(u -> u.contains(g) || g.contains(u))) continue;
            if (recent.stream().filter(r -> grams(r, 4).contains(g)).count() >= 2) hits.add(g);
        }
        for (String w : NON_WORD.split(line)) {
            if (w.length() < 2 || STOP.contains(w) || userWords.contains(w)) continue;
            if (recent.stream().filter(r -> r.contains(w)).count() >= 3 && !hits.contains(w)) hits.add(w);
        }
        if (LEAD_DOTS.matcher(line).find()
                && recent.stream().filter(r -> LEAD_DOTS.matcher(r).find()).count() >= 2) hits.add("첫머리 …");
        return hits.size() > 6 ? hits.subList(0, 6) : hits;
    }

    /** 답 안에 질문 문장이 있으면 그 문장 (끝 문장만이 아니라 어디든) */
    public static String asked(String line) {
        List<String> sentences = new ArrayList<>(List.of(SENTENCE.split(line.strip())));
        for (String s : sentences.reversed()) if (!s.isBlank() && PromptVars.isQuestion(s)) return s;
        return null;
    }

    public static Check check(
            String line,
            List<String> recent,
            PolicyState st,
            String move,
            List<String> userWords,
            boolean banmal,
            boolean userAsked) {
        String c = core(line);
        double sim = recent.stream().mapToDouble(r -> similarity(line, r)).max().orElse(0);
        boolean q = PromptVars.isQuestion(line);
        PolicyState.Question lq = st.lastQuestion;
        List<String> stale = st.stale.stream().filter(line::contains).toList();
        boolean reask = (q || line.contains("?"))
                && lq != null
                && (lq.status().equals("open") || lq.status().equals("deflected"))
                && (similarity(line, lq.text()) >= 0.3 || !stale.isEmpty());
        List<String> last3 =
                PromptVars.tail(recent, 3).stream().map(DialoguePolicy::core).toList();
        boolean opener = c.length() >= 2
                && last3.stream()
                        .anyMatch(r -> r.length() >= 2 && r.substring(0, 2).equals(c.substring(0, 2)));
        boolean ending = c.length() >= 2
                && last3.stream()
                        .anyMatch(r ->
                                r.length() >= 2 && r.substring(r.length() - 2).equals(c.substring(c.length() - 2)));
        boolean offQ = q && !move.equals("ask");
        // 질문 연속 (12/2 측정: 6턴 장면 대본에서 5답 중 4답이 "넌 ~?"로 끝남 — 글자가 달라 말끝 · 말버릇 검사가 못 잡았다):
        // 최근 답에 질문이 이미 HEAVY_Q개면 질문으로 끝나는 후보는 탈락. 다른 후보가 있으면 그쪽으로
        boolean heavyQ = q
                && PromptVars.tail(recent, RECENT).stream()
                                .filter(PromptVars::isQuestion)
                                .count()
                        >= HEAVY_Q;
        // 부정 꼬리("그냥 그렇다고" · "별 뜻 없어" · "~는 아니고"): bible 문장을 지워도 인물형에서 나오는 틀(v25 실험). 최근 답에 이미
        // 있는데 또 그 꼬리로 끝나면 벌점 — 틀 자체는 캐릭터의 것이라 금지하지 않고 되풀이만 본다
        boolean tailRepeat = TAIL.matcher(line.strip()).find()
                && PromptVars.tail(recent, 3).stream()
                        .anyMatch(r -> TAIL.matcher(r.strip()).find());
        List<String> sentences = List.of(SENTENCE.split(line.strip()));
        boolean honorific =
                banmal && sentences.stream().anyMatch(s -> HONORIFIC.matcher(s).find());
        boolean longLine = c.length() > 80;
        List<String> echo = echoes(line, recent, userWords);
        boolean regreet = GREETING.matcher(line.strip()).find()
                && st.lastMate != null
                && ("greet".equals(st.lastMate.move())
                        || GREETING.matcher(st.lastMate.line()).find());
        int advice = userAsked
                ? 0
                : (int) sentences.stream()
                        .filter(s -> ADVICE.matcher(s).find() && !PromptVars.isQuestion(s))
                        .count();
        double penalty = sim
                + (reask ? 1.0 : 0)
                + (stale.isEmpty() ? 0 : 0.2)
                + (opener ? 0.2 : 0)
                + (ending ? 0.2 : 0)
                + (offQ ? 0.3 : 0)
                + (heavyQ ? 0.6 : 0)
                + (tailRepeat ? 0.3 : 0)
                + (honorific ? 1.0 : 0)
                + (longLine ? 0.2 : 0)
                + Math.min(0.6, 0.15 * echo.size())
                + (regreet ? 0.5 : 0)
                + 0.25 * advice;
        if (c.isEmpty()) penalty = 9.0;
        boolean drop = reask || sim >= 0.5 || c.isEmpty() || honorific || heavyQ;
        return new Check(
                round(sim),
                q,
                reask,
                stale,
                opener,
                ending,
                honorific,
                longLine,
                echo,
                regreet,
                advice,
                round(penalty),
                drop);
    }

    /** 후보 둘 중 하나: 이미 흘린 a는 b가 A_MARGIN 이상 낫지 않으면 지킨다 */
    public static int pick(Check a, Check b) {
        if (!a.drop() && a.penalty() < ACCEPT && a.penalty() <= b.penalty() + A_MARGIN) return 0;
        if (a.drop() != b.drop()) return a.drop() ? 1 : 0;
        return a.penalty() <= b.penalty() ? 0 : 1;
    }

    // ---------- 5. 저장 ----------

    /** 답이 나간 뒤: 이번 행동과 나간 말을 적는다. 답 어디든 질문 문장이 있으면 그 문장을 '답 기다림'으로 */
    public static void commit(PolicyState st, String move, String line, String material, String ambient) {
        st.moves = new ArrayList<>(PromptVars.tail(append(st.moves, move), RECENT));
        st.lastMate = new PolicyState.LastMate(line, move);
        String q = PromptVars.isQuestion(line) ? line : asked(line);
        if (q != null) st.lastQuestion = new PolicyState.Question(q, "open");
        if (material != null) st.used = new ArrayList<>(PromptVars.tail(append(st.used, material), 30));
        if (move.equals("initiate") && material != null) st.mateDoing = material;
        if (move.equals("switch")) {
            st.topicStatus = "open";
        }
        if (ambient != null) {
            st.mateDoing = ambient;
            st.used = new ArrayList<>(PromptVars.tail(append(st.used, ambient), 30));
            st.beats = 0;
        } else st.beats = material != null ? 0 : st.beats + 1;
        st.turns++;
    }

    /** 메이트가 먼저 건 말(첫마디 · 반응) 뒤: 질문이면 답 기다림 */
    public static void commitOpened(PolicyState st, String trigger, String line) {
        st.lastMate = new PolicyState.LastMate(line, "GREETING".equals(trigger) ? "greet" : "event");
        if (PromptVars.isQuestion(line) || asked(line) != null)
            st.lastQuestion = new PolicyState.Question(PromptVars.isQuestion(line) ? line : asked(line), "open");
    }

    /** 말 걸기(IDLE) 앞: 물어 놓고 조용해졌으면 넘겨진 질문 */
    public static List<String> idleFacts(PolicyState st, String material, CharacterContent.Episode ep) {
        List<String> rows = new ArrayList<>();
        if (st.questionOpen()) {
            rows.add("네가 물은 '" + st.lastQuestion.text() + "'에 상대는 아직 아무 말이 없다.");
            st.stale = new ArrayList<>(staleWords(st.lastQuestion.text()));
            st.staleTurn = st.turns;
            st.lastQuestion = new PolicyState.Question(st.lastQuestion.text(), "deflected");
        }
        if (material != null) rows.add(MateScene.DOING + material);
        PolicyState.Thread th = threadOpen(st);
        if (th != null) rows.add("상대가 아까 꺼낸 얘기: '" + th.text() + "'");
        return rows;
    }

    /** 상대가 꺼낸 낱말 (말버릇 검사에서 뺀다): 최근 사용자 말 3개 + 이번 말 + 꺼내 둔 얘기 */
    public static List<String> userWords(List<ChatLine> history, String text, PolicyState st) {
        List<String> users = new ArrayList<>(PromptVars.tail(
                history.stream()
                        .filter(l -> ChatMessage.USER.equals(l.sender()))
                        .map(ChatLine::content)
                        .toList(),
                3));
        users.add(text);
        if (st.userThread != null) users.add(st.userThread.text());
        Set<String> words = new HashSet<>();
        for (String u : users) words.addAll(staleWords(u));
        return words.stream().sorted().limit(40).toList();
    }

    public static List<String> recentMate(List<ChatLine> history) {
        return PromptVars.tail(
                history.stream()
                        .filter(l -> !ChatMessage.USER.equals(l.sender()))
                        .map(l -> l.content().strip())
                        .toList(),
                RECENT);
    }

    private static Map<String, String> ordered(String... kv) {
        Map<String, String> m = new LinkedHashMap<>();
        for (int i = 0; i + 1 < kv.length; i += 2) m.put(kv[i], kv[i + 1]);
        return m;
    }

    private static List<String> append(List<String> xs, String x) {
        List<String> out = new ArrayList<>(xs);
        out.add(x);
        return out;
    }

    private static double round(double x) {
        return Math.round(x * 100) / 100.0;
    }

    static Map<String, Object> debug(Read rd, Guarded g, Facts f, String material) {
        Map<String, Object> d = new HashMap<>();
        d.put("read", rd.path + " · " + rd.move + (rd.why.isEmpty() ? "" : " · " + rd.why));
        d.put("move", g.move());
        d.put("why", g.why());
        d.put("facts", f.rows());
        if (material != null) d.put("material", material);
        return d;
    }
}
