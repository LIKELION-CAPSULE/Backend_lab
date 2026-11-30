package com.capsule.dialogue.dto;

/**
 * 상태 반응 대사 하나와 그 감정 (명세 19). emotion은 못 정했으면 null
 *
 * @param narration 대사 위 지문 (메이트 반응, 2026-11-29). 미리 쓴 대사 · 메이트가 아닌 캐릭터는 null
 * @param voice 답의 '목소리:' 줄 (ADR 0045, 음성 태그 이름). 없으면 null
 */
public record ReactionLine(String content, String emotion, String narration, String voice) {

    public ReactionLine(String content, String emotion, String narration) {
        this(content, emotion, narration, null);
    }

    public ReactionLine(String content, String emotion) {
        this(content, emotion, null, null);
    }
}
