package com.capsule.session.repository;

import com.capsule.session.domain.MateConnection;
import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

public interface MateConnectionRepository extends JpaRepository<MateConnection, Long> {

    /** 진행 중인 연결만 (끝난 연결이면 0행) */
    @Modifying
    @Query(
            value = "UPDATE connections SET message_count = message_count + 1 WHERE id = :id AND ended_at IS NULL",
            nativeQuery = true)
    int incrementMessageCount(long id);

    /** 지금 배경 바꾸기 (ADR 0032). 진행 중인 연결만 (끝난 연결이면 0행) */
    @Modifying
    @Query(
            value = "UPDATE connections SET background_code = :code WHERE id = :id AND ended_at IS NULL",
            nativeQuery = true)
    int updateBackground(long id, String code);

    /**
     * 연결 중 단계 상승 알림 (api.md 21): 더 높은 단계일 때만 올린다. 1행이면 이번에 처음 알릴 단계
     * (heartbeat가 겹쳐 와도 한 번만 알리게 조건부 UPDATE)
     */
    @Modifying
    @Query(
            value = "UPDATE connections SET notified_stage = :stage WHERE id = :id AND ended_at IS NULL"
                    + " AND coalesce(notified_stage, :baseline) < :stage",
            nativeQuery = true)
    int raiseNotifiedStage(long id, int baseline, int stage);

    @Query(value = "SELECT background_code FROM connections WHERE id = :id", nativeQuery = true)
    Optional<String> findBackgroundCode(long id);

    Optional<MateConnection> findByUserIdAndEndedAtIsNull(long userId);

    /** 홈의 마지막 메이트 (api.md 11): 가장 최근에 시작한 연결. 취소한 연결(22 CANCELLED)은 빼고 */
    @Query("select s from MateConnection s where s.userId = :userId"
            + " and (s.endType is null or s.endType <> 'CANCELLED') order by s.startedAt desc, s.id desc")
    List<MateConnection> latestConnections(long userId, org.springframework.data.domain.Limit limit);

    default Optional<MateConnection> lastConnection(long userId) {
        return latestConnections(userId, org.springframework.data.domain.Limit.of(1)).stream()
                .findFirst();
    }

    /** 쓰는 요청끼리(종료 연타, 자동 마감, heartbeat, 이벤트 재전송) 같은 세션을 한 줄로 세운다 */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<MateConnection> findWithLockById(long id);

    /** 홈 오늘 시간 (api.md 11): 이 기간에 끝난 연결의 함께한 시간 · 연결 시간 합. 취소한 연결(22 CANCELLED)은 빼고 */
    @Query("select coalesce(sum(s.presentSeconds), 0) from MateConnection s where s.userId = :userId"
            + " and s.endedAt >= :from and s.endedAt < :to and s.endType <> 'CANCELLED'")
    int homePresentSeconds(long userId, Instant from, Instant to);

    @Query("select coalesce(sum(s.connectedSeconds), 0) from MateConnection s where s.userId = :userId"
            + " and s.endedAt >= :from and s.endedAt < :to and s.endType <> 'CANCELLED'")
    int homeConnectedSeconds(long userId, Instant from, Instant to);

    /**
     * 이 기간에 끝난 연결의 연결 시간 합 (청소년 3시간, api.md 16). 취소한 연결도 센다: 취소로 끊어 제한을 피하지 못하게
     */
    @Query("select coalesce(sum(s.connectedSeconds), 0) from MateConnection s"
            + " where s.userId = :userId and s.endedAt >= :from and s.endedAt < :to")
    int connectedSecondsEndedBetween(long userId, Instant from, Instant to);

    /** 이 메이트와 연결한 적이 있는지 (첫 만남, api.md 16). 지금 만든 연결과 취소한 연결(22 CANCELLED)은 빼고 센다 */
    @Query("select count(s) > 0 from MateConnection s where s.userId = :userId and s.characterId = :characterId"
            + " and s.id <> :id and (s.endType is null or s.endType <> 'CANCELLED')")
    boolean metBefore(long userId, long characterId, long id);

    /**
     * 이 연결보다 앞서(id가 작은 = 먼저 시작한) 이 메이트와 연결한 적이 있는지 (22 · 23 firstMeet, 2026-12-01).
     * 끝난 뒤 다시 볼 때(23)는 뒤에 생긴 연결을 세면 안 돼서 metBefore와 따로 둔다. 취소한 연결은 빼고
     */
    @Query("select count(s) > 0 from MateConnection s where s.userId = :userId and s.characterId = :characterId"
            + " and s.id < :id and (s.endType is null or s.endType <> 'CANCELLED')")
    boolean metEarlier(long userId, long characterId, long id);

    /**
     * 내 메이트 (api.md 37): 끝난 연결을 메이트별로 모은 값, 마지막 연결 시작이 최근인 순. 취소한 연결은 빼고.
     * 연결 수 · 시간 합계는 연결 시간 minSeconds 이상만 (짧은 연결 제외, 2026-12-01). 짧은 연결만 있는 메이트도 행은 남는다
     */
    @Query("select s.characterId as mateId, min(s.startedAt) as firstMetAt, max(s.startedAt) as lastConnectedAt,"
            + " sum(case when s.connectedSeconds >= :minSeconds then 1L else 0L end) as connectionCount,"
            + " coalesce(sum(case when s.connectedSeconds >= :minSeconds then s.presentSeconds else 0 end), 0)"
            + " as presentSeconds,"
            + " coalesce(sum(case when s.connectedSeconds >= :minSeconds then s.connectedSeconds else 0 end), 0)"
            + " as connectedSeconds"
            + " from MateConnection s where s.userId = :userId and s.endedAt is not null and s.endType <> 'CANCELLED'"
            + " group by s.characterId order by max(s.startedAt) desc, s.characterId")
    List<MateTotals> mateTotals(long userId, int minSeconds);

    /** 내 메이트 recent (api.md 37): 이 메이트와 최근 끝난 연결 limit개. 취소한 연결 · 짧은 연결은 빼고 */
    @Query("select s from MateConnection s where s.userId = :userId and s.characterId = :characterId"
            + " and s.endedAt is not null and s.endType <> 'CANCELLED' and s.connectedSeconds >= :minSeconds"
            + " order by s.endedAt desc, s.id desc")
    List<MateConnection> recentEnded(
            long userId, long characterId, int minSeconds, org.springframework.data.domain.Limit limit);

    /**
     * 끝난 연결 목록 (api.md 54): 시작 시각 최신순 키셋 페이지. [from, to)에 시작, (beforeStartedAt, beforeId)보다 앞.
     * 메이트 조건이 없으면 allMates = true (null 파라미터 대신, 타입을 못 정하는 일이 없게)
     */
    @Query("select s from MateConnection s where s.userId = :userId and s.endedAt is not null"
            + " and s.endType <> 'CANCELLED' and s.connectedSeconds >= :minSeconds"
            + " and (:allMates = true or s.characterId = :mateId)"
            + " and s.startedAt >= :from and s.startedAt < :to"
            + " and (s.startedAt < :beforeStartedAt or (s.startedAt = :beforeStartedAt and s.id < :beforeId))"
            + " order by s.startedAt desc, s.id desc")
    List<MateConnection> endedPage(
            long userId,
            int minSeconds,
            boolean allMates,
            long mateId,
            Instant from,
            Instant to,
            Instant beforeStartedAt,
            long beforeId,
            org.springframework.data.domain.Limit limit);

    /** 내 기록 (api.md 38): 이 기간에 시작한 끝난 연결. 취소한 연결은 빼고 */
    @Query("select s from MateConnection s where s.userId = :userId and s.endedAt is not null"
            + " and s.endType <> 'CANCELLED'"
            + " and s.startedAt >= :from and s.startedAt < :to order by s.startedAt, s.id")
    List<MateConnection> endedStartedBetween(long userId, Instant from, Instant to);

    @Query("select s.id from MateConnection s where s.endedAt is null"
            + " and coalesce(s.lastHeartbeatAt, s.startedAt) < :cutoff")
    List<Long> findStaleIds(Instant cutoff);
}
