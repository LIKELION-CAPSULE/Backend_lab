package com.capsule.session.dto;

/**
 * api.md 21. 연결 시작부터 누적(초). 검사는 서비스가 한다.
 *
 * @param tapCount 쓰다듬은 횟수 누적 (선택, 2026-12-01). 없으면 지난 값 그대로
 */
public record HeartbeatRequest(
        Integer connectedSeconds,
        Integer presentSeconds,
        Integer cameraOnSeconds,
        Integer pipSeconds,
        Integer tapCount) {}
