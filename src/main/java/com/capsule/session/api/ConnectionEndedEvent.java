package com.capsule.session.api;

import java.time.Instant;

/**
 * 연결 끝 (명세 22 · 자동 마감, 취소 포함). 운영 신호(ops, analytics.md connection_ended)가 받는다.
 * 취소(CANCELLED)는 정산하지 않아 단계 전후가 같다
 */
public record ConnectionEndedEvent(
        long userId,
        long connectionId,
        long mateId,
        String endType,
        int connectedSeconds,
        int presentSeconds,
        int awaySeconds,
        int messageCount,
        int returnCount,
        int tapCount,
        int stageBefore,
        int stageAfter,
        Instant at) {}
