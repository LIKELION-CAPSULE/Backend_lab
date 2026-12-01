package com.capsule.dialogue.service;

import com.capsule.common.time.ClockConfig;
import com.capsule.content.api.ContentTypes.CharacterInfo;
import com.capsule.dialogue.client.Llm;
import com.capsule.dialogue.domain.ChatMessage;
import com.capsule.dialogue.domain.PromptVersion;
import com.capsule.dialogue.dto.ChatLine;
import java.time.Clock;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Collectors;

/** 프롬프트 변수({{이름}})와 대화 기록을 만드는 공통 함수. 파이프라인·작성기·실험실이 같은 값을 쓰도록 한곳에 둔다 */
public final class PromptVars {
    private PromptVars() {}

    private static final DateTimeFormatter NOW = DateTimeFormatter.ofPattern("yyyy-MM-dd (E) HH:mm", Locale.KOREAN);

    /** characterName · personality · intro */
    public static Map<String, String> character(CharacterInfo c) {
        Map<String, String> vars = new HashMap<>();
        vars.put("characterName", c.name());
        vars.put(
                "personality",
                c.personality() == null || c.personality().isEmpty() ? "정해지지 않음" : String.join(", ", c.personality()));
        vars.put("intro", c.intro() == null ? "" : c.intro());
        return vars;
    }

    public static String now(Clock clock) {
        return ZonedDateTime.now(clock.withZone(ClockConfig.KST)).format(NOW);
    }

    /** 뒤에서 n개 (모자라면 전부) */
    public static <T> List<T> tail(List<T> lines, int n) {
        return lines.subList(Math.max(0, lines.size() - n), lines.size());
    }

    /** 메이트 말로 시작하는 대화(말 걸기가 첫 줄) 앞에 넣는 사용자 차례: LLM 대화는 사용자 차례로 시작해야 한다 */
    static final String CONNECTED = "(연결됨)";

    /**
     * 최근 limit개 안의 대화를 LLM 대화 턴으로 ({@link #window}). 사용자 말로 시작해야 해서, 연결 처음부터 다 들어갈 때 메이트 말이
     * 먼저면 "(연결됨)" 한 차례를 앞에 둔다(19 반응 대사도 대화에 남으므로 말 걸기가 첫 줄일 수 있다, ADR 0047).
     * 창이 밀려 앞이 잘린 대화면 전처럼 앞쪽 메이트 말을 버린다(대화 중간에 "연결됨"이 끼면 다시 인사한다)
     */
    public static List<Llm.ChatTurn> turns(List<ChatLine> history, int limit) {
        List<Llm.ChatTurn> turns = new ArrayList<>();
        List<ChatLine> lines = window(history, limit);
        boolean fromStart = lines.size() == history.size();
        // 지문을 남길 메이트 턴: 끝에서 NARRATED개 (그 앞은 표정 줄만)
        int narratedFrom = lines.size();
        for (int i = lines.size() - 1, seen = 0; i >= 0 && seen < NARRATED; i--)
            if (!ChatMessage.USER.equals(lines.get(i).sender())) {
                narratedFrom = i;
                seen++;
            }
        for (int i = 0; i < lines.size(); i++) {
            ChatLine l = lines.get(i);
            boolean user = ChatMessage.USER.equals(l.sender());
            String situation = user ? null : MateScene.situationOf(l.aside());
            if (turns.isEmpty() && !user && !fromStart) continue;
            // 19 반응 대사 앞에는 그때 일어난 일을 사용자 차례로: 반응을 만들 때와 같은 모양이라 메이트가 "왔냐"를 왜 했는지 안다
            // (상황 없이 반응 줄만 보이면 복귀한 상대에게 또 인사했다, 2026-11-30 품질 테스트)
            if (situation != null) turns.add(new Llm.ChatTurn("user", SITUATION_PREFIX + situation + ")"));
            else if (turns.isEmpty() && !user) turns.add(new Llm.ChatTurn("user", CONNECTED));
            // 메이트 답장은 답한 형식 그대로(표정 · 지문 · 말): 형식을 지키고 바로 앞 동작을 이어 간다 (ADR 0039).
            // 지문은 최근 NARRATED개 답에만: 다 보이면 같은 소품을 되풀이했고(2026-11-29 "빨대" 14턴 중 10번), 하나만 보이면
            // 이미 뺀 이어폰을 또 뺐다(2026-11-30 품질 테스트). 상황 줄은 위에서 사용자 차례로 옮겼으니 뺀다
            String aside =
                    MateScene.withoutSituation(i >= narratedFrom ? l.aside() : MateScene.withoutNarration(l.aside()));
            String text = user || aside == null ? l.content() : aside + "\n" + MateScene.SPOKEN + " " + l.content();
            turns.add(new Llm.ChatTurn(user ? "user" : "assistant", text));
        }
        return turns;
    }

    /** 지문을 남기는 최근 메이트 답 수 (ADR 0047. 0042는 1이었다) */
    static final int NARRATED = 3;

    /** 반응 대사 앞에 넣는 사용자 차례의 머리 ("(방금 일어난 일: …)", ReactionWriter가 반응을 만들 때와 같은 말) */
    public static final String SITUATION_PREFIX = "(방금 일어난 일: ";

    /**
     * 최근 limit줄 안의 창. limit을 넘으면 앞을 limit/3 줄 단위로만 잘라 낸다: 매 턴 창이 한 줄씩 밀리면 접두사가 처음부터 달라져
     * 히스토리 캐시가 늘 빗나간다 (ADR 0047). limit 30이면 21~30줄 사이에서 돌고 창의 시작은 다섯 턴에 한 번 옮겨 간다
     */
    static List<ChatLine> window(List<ChatLine> history, int limit) {
        int over = history.size() - limit;
        if (over <= 0) return history;
        int step = Math.max(1, limit / 3);
        int drop = ((over + step - 1) / step) * step;
        return history.subList(Math.min(drop, history.size()), history.size());
    }

    /**
     * 지난 대화에 캐시 지점 (ADR 0047): 끝에서 NARRATED + 1번째 메이트 턴에. 최근 NARRATED개 메이트 턴은 이번엔 지문까지 들어가고
     * 다음 턴엔 그중 하나가 지문을 잃어 글이 달라지지만, 그 앞은 다음 턴에도 똑같아서 고정 블록 + 지난 대화를 캐시에서 읽는다.
     * 메이트 턴이 그보다 적으면 그대로
     */
    public static void cacheHistory(List<Llm.ChatTurn> turns) {
        int seen = 0;
        for (int i = turns.size() - 1; i >= 0; i--) {
            if (!"assistant".equals(turns.get(i).role())) continue;
            if (++seen == NARRATED + 1) {
                turns.set(i, new Llm.ChatTurn("assistant", turns.get(i).text(), true));
                return;
            }
        }
    }

    /**
     * 질문으로 끝나는 말인지 (되묻기 힌트 · 소재 조건 · 품질 '질문 끝' 비율이 같은 셈을 쓴다, ADR 0053): '?'로 끝나거나,
     * 문장부호 · 공백을 뗀 끝이 냐 · 니("왔냐." · "뭐 하니"), 또는 -(으)ㄹ까 · -(으)ㄹ래("갈까" · "할래": 앞 글자 받침이 ㄹ일 때만.
     * "그러니까" · "뭐래" · "품절이래"는 평서문). "아니"와 는데 · 지 · 나도 평서문에 흔해 세지 않는다
     */
    public static boolean isQuestion(String said) {
        if (said == null) return false;
        String s = said.strip();
        if (s.endsWith("?") || s.endsWith("？")) return true;
        String bare = s.replaceAll("[\\p{P}\\p{S}\\s]+$", "");
        if (bare.length() < 2) return false;
        char last = bare.charAt(bare.length() - 1);
        char before = bare.charAt(bare.length() - 2);
        if (last == '냐') return true;
        // '-다니' · '-라니'는 놀람 · 되받음("당연하다니." "믿으라니.")이지 질문이 아니다: 질문으로 잡히면 상태에 '답 기다림'이 남아
        // 다음 턴에 "네가 물은 '당연하다니.'에…" 사실 줄이 들어갔다 (12/2 개발 서버)
        if (last == '니') return !bare.endsWith("아니") && !bare.endsWith("다니") && !bare.endsWith("라니");
        boolean rieul = before >= 0xAC00 && before <= 0xD7A3 && (before - 0xAC00) % 28 == 8; // 받침 ㄹ
        return (last == '까' || last == '래') && rieul;
    }

    /** 대사의 {name} 자리를 이름으로 */
    public static String named(String text, String nickname) {
        return text.replace("{name}", name(nickname));
    }

    /** 대사의 {name} 자리에 넣을 이름: 닉네임, 비었으면 "너" */
    public static String name(String nickname) {
        return nickname == null || nickname.isBlank() ? "너" : nickname;
    }

    private static final java.util.regex.Pattern SUBJECT = java.util.regex.Pattern.compile("사용자(은|는|이|가|을|를|과|와)?");

    /**
     * 기억 · 로어북 문장의 주어 '사용자'를 상대 이름으로 (ADR 0053). 바로 붙은 조사는 이름의 받침에 맞춘다:
     * "사용자는 고2" → "민수는 고2" · "채린은 고2". 그 밖의 조사(의 · 도 · 한테)는 그대로 이어 붙인다
     */
    public static String subject(String text, String name) {
        boolean closed = batchim(name);
        return SUBJECT.matcher(text).replaceAll(m -> {
            String p = m.group(1) == null ? "" : m.group(1);
            String fixed = switch (p) {
                case "은", "는" -> closed ? "은" : "는";
                case "이", "가" -> closed ? "이" : "가";
                case "을", "를" -> closed ? "을" : "를";
                case "과", "와" -> closed ? "과" : "와";
                default -> p;
            };
            return java.util.regex.Matcher.quoteReplacement(name + fixed);
        });
    }

    /** 끝 글자에 받침이 있는지. 한글이 아니면(영문 · 숫자 닉네임) 없는 것으로 */
    // ponytail: 영문 닉네임("Kim")의 받침은 못 잰다. 거슬리면 끝 글자의 발음표를 둔다
    static boolean batchim(String name) {
        if (name == null || name.isEmpty()) return false;
        char last = name.charAt(name.length() - 1);
        return last >= 0xAC00 && last <= 0xD7A3 && (last - 0xAC00) % 28 != 0;
    }

    /** 요약·평가용 대화록: "사용자: …" / "채린: …" */
    public static String transcript(List<ChatLine> lines, String characterName) {
        return transcript(lines, "사용자", characterName).strip();
    }

    /** 대화록 한 줄씩: "{userLabel}: …" / "{characterName}: …" */
    public static String transcript(List<ChatLine> lines, String userLabel, String characterName) {
        return lines.stream()
                .map(l -> (ChatMessage.USER.equals(l.sender()) ? userLabel : characterName) + ": " + l.content())
                .collect(Collectors.joining("\n"));
    }

    /** 실험실 trace용: 키 → {id, version, status} */
    public static Map<String, Object> versions(List<PromptVersion> used) {
        Map<String, Object> m = new LinkedHashMap<>();
        for (PromptVersion v : used)
            m.put(v.getPromptKey(), Map.of("id", v.getId(), "version", v.getVersion(), "status", v.getStatus()));
        return m;
    }

    public static List<Long> ids(List<PromptVersion> used) {
        return used.stream().map(PromptVersion::getId).toList();
    }

    public static String orNone(String s, String none) {
        return s == null || s.isBlank() ? none : s;
    }
}
