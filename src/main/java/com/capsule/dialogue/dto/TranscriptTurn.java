package com.capsule.dialogue.dto;

import java.util.List;

/**
 * 평가 결과의 대화 한 턴. 실패하면 reply null, error에 이유 (그 뒤 턴은 돌리지 않음).
 *
 * @param narration 지문 (말풍선 위). 없거나 메이트 구조가 아니면 null. 2026-11-29 전 결과에는 없음
 * @param materials 이번 턴 상황 카드에 들어간 소재 (MateScene.materials). 메이트 구조가 아니면 빈 목록
 */
public record TranscriptTurn(
        String user,
        String reply,
        String emotion,
        Integer affinity,
        long latencyMs,
        String error,
        String narration,
        List<String> materials) {

    public TranscriptTurn {
        materials = materials == null ? List.of() : List.copyOf(materials);
    }
}
