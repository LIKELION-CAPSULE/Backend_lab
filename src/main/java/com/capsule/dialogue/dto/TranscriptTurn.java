package com.capsule.dialogue.dto;

import java.util.List;

/**
 * 평가 결과의 대화 한 턴. 실패하면 reply null, error에 이유 (답장 턴이면 그 뒤 턴은 돌리지 않음).
 *
 * @param user 사용자 말. '@'로 시작하면 사용자 말이 아니라 19 상태 반응 트리거(@IDLE · @AWAY · @AWAY_2 · @RETURN): reply가 그 반응 대사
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

    public static final String REACTION = "@";

    public TranscriptTurn {
        materials = materials == null ? List.of() : List.copyOf(materials);
    }

    /** 상태 반응 턴인가 (대본의 @트리거) */
    public boolean isReaction() {
        return user != null && user.startsWith(REACTION);
    }
}
