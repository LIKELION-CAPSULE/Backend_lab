package com.capsule.session.api;

import java.time.Instant;

/** session 모듈이 내보내는 DTO 모음. */
public final class SessionTypes {

    private SessionTypes() {}

    /**
     * endedAt이 null이면 진행 중. characterId = 이번 연결의 메이트.
     * roomId는 2026-11-23 스터디룸 삭제 뒤 늘 0 (모양을 지키려고 남김, 연결 단계 정리 때 지움)
     */
    public record SessionInfo(long id, long userId, long roomId, long characterId, Instant startedAt, Instant endedAt) {

        public boolean inProgress() {
            return endedAt == null;
        }
    }

    /**
     * 상태 기록으로 저장된 이벤트 (api.md 18).
     *
     * @param type 베타 이벤트 PRESENT · AWAY · RETURN · IDLE_TALK. 옛 행에는 옛 type이 남아 있을 수 있다
     */
    public record SessionEventInfo(long id, long sessionId, String type, Instant occurredAt) {}

    /**
     * 연결 종료 정보. endType: NORMAL · AUTO_AWAY · MINOR_LIMIT · AUTO_CLOSED (api.md 22)
     *
     * @param connectedSeconds 연결 시간 (끊을 때 받은 값)
     */
    public record SessionClosing(
            long sessionId,
            long userId,
            long characterId,
            String characterName,
            String endType,
            int connectedSeconds) {}
}
