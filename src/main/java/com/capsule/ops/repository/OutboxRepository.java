package com.capsule.ops.repository;

import java.time.Duration;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * 보낼 표 ops_outbox (ADR 0056). 쌓기는 이벤트를 받은 트랜잭션 안에서, 집기는 SKIP LOCKED로 (서버가 여러 대여도 한 번만).
 * 집을 때 다음 시도 시각을 미뤄 두는 것이 '빌림'이다: 보내다 죽으면 그 시각 뒤에 다른 배치가 다시 집는다
 */
@Repository
@RequiredArgsConstructor
public class OutboxRepository {

    /** 이 횟수만큼 실패하면 포기 (행은 남고 7일 뒤 지움) */
    public static final int MAX_ATTEMPTS = 10;

    private static final Duration LEASE = Duration.ofMinutes(2);

    private final JdbcClient jdbc;

    /** 집은 행 */
    public record Row(long id, String sink, String target, String payload, int attempts) {}

    public void add(String sink, String target, String payloadJson) {
        jdbc.sql("INSERT INTO ops_outbox (sink, target, payload) VALUES (:sink, :target, CAST(:payload AS jsonb))")
                .param("sink", sink)
                .param("target", target)
                .param("payload", payloadJson)
                .update();
    }

    /** 보낼 때가 된 행을 오래된 것부터 limit개 집는다 (빌림: 다음 시도를 LEASE 뒤로) */
    public List<Row> claim(int limit) {
        return jdbc
                .sql("""
                        UPDATE ops_outbox o
                           SET attempts = o.attempts + 1,
                               next_attempt_at = now() + make_interval(secs => :lease)
                         WHERE o.id IN (SELECT id FROM ops_outbox
                                         WHERE sent_at IS NULL AND next_attempt_at <= now() AND attempts < :max
                                         ORDER BY id LIMIT :limit FOR UPDATE SKIP LOCKED)
                        RETURNING o.id, o.sink, o.target, o.payload::text AS payload, o.attempts""")
                .param("lease", LEASE.toSeconds())
                .param("max", MAX_ATTEMPTS)
                .param("limit", limit)
                .query((rs, n) -> new Row(
                        rs.getLong("id"),
                        rs.getString("sink"),
                        rs.getString("target"),
                        rs.getString("payload"),
                        rs.getInt("attempts")))
                .list()
                .stream()
                .sorted(java.util.Comparator.comparingLong(Row::id))
                .toList();
    }

    public void sent(List<Long> ids) {
        if (ids.isEmpty()) return;
        jdbc.sql("UPDATE ops_outbox SET sent_at = now() WHERE id IN (:ids)")
                .param("ids", ids)
                .update();
    }

    /** 실패: after 뒤에 다시 */
    public void later(List<Long> ids, Duration after) {
        if (ids.isEmpty()) return;
        jdbc.sql("UPDATE ops_outbox SET next_attempt_at = now() + make_interval(secs => :secs) WHERE id IN (:ids)")
                .param("secs", after.toSeconds())
                .param("ids", ids)
                .update();
    }

    /** 보냈거나 포기한 지 7일 지난 행을 지운다 */
    public int purge() {
        return jdbc.sql("""
                        DELETE FROM ops_outbox
                         WHERE created_at < now() - interval '7 days'
                           AND (sent_at IS NOT NULL OR attempts >= :max)""").param("max", MAX_ATTEMPTS).update();
    }
}
