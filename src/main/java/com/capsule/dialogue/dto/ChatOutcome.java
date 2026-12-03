package com.capsule.dialogue.dto;

import java.util.List;
import java.util.Map;

/**
 * 답장 한 턴의 결과.
 *
 * @param emotion 캐릭터 감정 이름 (첫 문장). 못 정했으면 null
 * @param lines 문장마다 표정 · 말 (명세 20 lines). 이어 붙이면(공백 하나) reply
 * @param trace 실험실에 보여 줄 중간 결과 (쓴 프롬프트 버전 등). 서비스 응답에는 넣지 않는다
 */
public record ChatOutcome(String reply, String emotion, List<Line> lines, Map<String, Object> trace) {

    /** 한 문장과 그 문장의 표정 (표정이 없거나 목록 밖이면 null) */
    public record Line(String emotion, String content) {}

    public static ChatOutcome of(String reply, String emotion, Map<String, Object> trace) {
        return new ChatOutcome(reply, emotion, List.of(new Line(emotion, reply)), trace);
    }

    public static ChatOutcome of(List<Line> lines, Map<String, Object> trace) {
        return new ChatOutcome(
                joined(lines), lines.isEmpty() ? null : lines.get(0).emotion(), List.copyOf(lines), trace);
    }

    public static String joined(List<Line> lines) {
        return String.join(" ", lines.stream().map(Line::content).toList());
    }
}
