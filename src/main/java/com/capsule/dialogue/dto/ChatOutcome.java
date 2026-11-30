package com.capsule.dialogue.dto;

import java.util.Map;

/**
 * 답장 한 턴의 결과.
 *
 * @param emotion 캐릭터 감정 이름. 못 정했으면 null
 * @param trace 실험실에 보여 줄 중간 결과 (쓴 프롬프트 버전 등). 서비스 응답에는 넣지 않는다
 */
public record ChatOutcome(String reply, String emotion, Map<String, Object> trace) {

    public static ChatOutcome of(String reply, String emotion, Map<String, Object> trace) {
        return new ChatOutcome(reply, emotion, trace);
    }
}
