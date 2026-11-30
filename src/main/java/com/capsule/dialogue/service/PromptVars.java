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

    /** 감정 이름을 후보 목록에 맞춘다. 후보에 없으면 null */
    public static String emotion(String raw, List<String> allowed) {
        if (raw == null) return null;
        String e = raw.strip().toUpperCase(Locale.ROOT);
        return allowed.contains(e) ? e : null;
    }

    /** 뒤에서 n개 (모자라면 전부) */
    public static <T> List<T> tail(List<T> lines, int n) {
        return lines.subList(Math.max(0, lines.size() - n), lines.size());
    }

    /** 최근 limit개를 LLM 대화 턴으로. 사용자 말로 시작해야 해서 앞쪽 캐릭터 말은 버린다 */
    public static List<Llm.ChatTurn> turns(List<ChatLine> history, int limit) {
        List<Llm.ChatTurn> turns = new ArrayList<>();
        List<ChatLine> lines = tail(history, limit);
        int last = lines.size() - 1;
        while (last >= 0 && ChatMessage.USER.equals(lines.get(last).sender())) last--;
        for (int i = 0; i < lines.size(); i++) {
            ChatLine l = lines.get(i);
            boolean user = ChatMessage.USER.equals(l.sender());
            if (turns.isEmpty() && !user) continue;
            // 메이트 답장은 답한 형식 그대로(표정 · 지문 · 말): 형식을 지키고 바로 앞 동작을 이어 간다 (ADR 0039).
            // 지문은 바로 앞 답에만: 앞 답들의 동작 · 소품이 다 보이면 같은 소품을 되풀이했다 (2026-11-29 실제 키, "빨대" 14턴 중 10번)
            String aside = i == last ? l.aside() : MateScene.withoutNarration(l.aside());
            String text = user || aside == null ? l.content() : aside + "\n" + MateScene.SPOKEN + " " + l.content();
            turns.add(new Llm.ChatTurn(user ? "user" : "assistant", text));
        }
        return turns;
    }

    /** 대사의 {name} 자리를 이름으로 */
    public static String named(String text, String nickname) {
        return text.replace("{name}", name(nickname));
    }

    /** 대사의 {name} 자리에 넣을 이름: 닉네임, 비었으면 "너" */
    public static String name(String nickname) {
        return nickname == null || nickname.isBlank() ? "너" : nickname;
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
