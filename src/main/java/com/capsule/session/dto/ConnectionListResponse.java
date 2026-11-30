package com.capsule.session.dto;

import java.time.Instant;
import java.util.List;

/**
 * api.md 54 끝난 연결 목록. 시작 시각 최신순, 짧은 연결(60초 미만) · 취소 · 진행 중은 빠짐.
 *
 * @param nextCursor 다음 페이지가 있으면 값, 없으면 null
 */
public record ConnectionListResponse(List<Item> connections, String nextCursor) {

    public record Item(
            long connectionId,
            long mateId,
            String mateName,
            Instant startedAt,
            Instant endedAt,
            int connectedSeconds,
            int presentSeconds) {}
}
