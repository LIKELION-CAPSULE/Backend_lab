package com.capsule.session.dto;

/**
 * api.md 22. 시간 칸은 heartbeat와 같다. endType: NORMAL(기본) · AUTO_AWAY · MINOR_LIMIT.
 *
 * @param tapCount 쓰다듬은 횟수 누적 (선택, 2026-12-01). 없으면 마지막 heartbeat 값
 */
public record EndRequest(
        Integer connectedSeconds,
        Integer presentSeconds,
        Integer cameraOnSeconds,
        Integer pipSeconds,
        String endType,
        Integer tapCount) {}
