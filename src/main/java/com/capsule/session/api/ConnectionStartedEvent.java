package com.capsule.session.api;

import java.time.Instant;

/**
 * 연결 시작 (명세 16). 운영 신호(ops, analytics.md connection_started)가 받는다.
 *
 * @param episode 이 연결의 장면 코드. 에피소드가 없는 메이트면 null
 */
public record ConnectionStartedEvent(
        long userId,
        long connectionId,
        long mateId,
        String mateName,
        String episode,
        int stage,
        boolean firstMeet,
        Instant at) {}
