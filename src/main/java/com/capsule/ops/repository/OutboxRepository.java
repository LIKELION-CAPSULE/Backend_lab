package com.capsule.ops.repository;

import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Savepoint;
import java.time.Duration;
import java.util.List;
import javax.sql.DataSource;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DataSourceUtils;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * 보낼 표 ops_outbox (ADR 0056). 쌓기는 이벤트를 받은 트랜잭션 안에서, 집기는 SKIP LOCKED로 (서버가 여러 대여도 한 번만).
 * 집을 때 다음 시도 시각을 미뤄 두는 것이 '빌림'이다: 보내다 죽으면 그 시각 뒤에 다른 배치가 다시 집는다
 */
@Repository
public class OutboxRepository {

    public OutboxRepository(JdbcClient jdbc, DataSource dataSource) {
        this.jdbc = jdbc;
        this.dataSource = dataSource;
    }

    private final DataSource dataSource;

    /** 이 횟수만큼 실패하면 포기 (행은 남고 7일 뒤 지움) */
    public static final int MAX_ATTEMPTS = 10;

    /** 한 번 비우기의 최악 시간(Mixpanel 4묶음 × 20초 + Slack)보다 길게: 짧으면 다른 서버가 같은 행을 다시 집는다 */
    private static final Duration LEASE = Duration.ofMinutes(5);

    private final JdbcClient jdbc;

    /** 집은 행 */
    public record Row(long id, String sink, String target, String payload, int attempts) {}

    /**
     * 업무 트랜잭션 안이면 savepoint로 감싼다: PostgreSQL은 트랜잭션 안의 문장 하나가 실패하면 트랜잭션 전체를 버리므로,
     * 이 INSERT가 실패해도 업무(답장 저장 등)는 커밋되게 (리뷰 2026-12-01). 트랜잭션 관리자의 NESTED는 JPA 기본 설정이 막고(공용 설정),
     * 새 연결을 잡는 REQUIRES_NEW는 작은 풀에서 피해, 트랜잭션에 묶인 연결에 직접 건다
     */
    public void add(String sink, String target, String payloadJson) {
        if (!TransactionSynchronizationManager.isActualTransactionActive()) {
            insert(sink, target, payloadJson);
            return;
        }
        Connection c = DataSourceUtils.getConnection(dataSource);
        Savepoint sp;
        try {
            sp = c.setSavepoint();
        } catch (SQLException e) {
            throw new IllegalStateException("savepoint를 못 만듦", e);
        }
        try {
            insert(sink, target, payloadJson);
            c.releaseSavepoint(sp);
        } catch (RuntimeException | SQLException e) {
            try {
                c.rollback(sp); // 업무 트랜잭션은 살린다
            } catch (SQLException ignored) {
                // 되돌리기도 실패하면 원래 예외를 올린다
            }
            throw e instanceof RuntimeException r ? r : new IllegalStateException(e);
        } finally {
            DataSourceUtils.releaseConnection(c, dataSource);
        }
    }

    private void insert(String sink, String target, String payloadJson) {
        jdbc.sql("INSERT INTO ops_outbox (sink, target, payload) VALUES (:sink, :target, CAST(:payload AS jsonb))")
                .param("sink", sink)
                .param("target", target)
                .param("payload", payloadJson)
                .update();
    }

    /**
     * 보낼 때가 된 행 중 keys 것만 오래된 것부터 limit개 집는다 (빌림: 다음 시도를 LEASE 뒤로).
     * key는 `MIXPANEL` · `SLACK:<채널>`처럼 sink에 target을 붙인 것: 이 서버가 보낼 수 있는 행만 집는다
     */
    public List<Row> claim(int limit, List<String> keys) {
        if (keys.isEmpty()) return List.of();
        return jdbc
                .sql("""
                        UPDATE ops_outbox o
                           SET attempts = o.attempts + 1,
                               next_attempt_at = now() + make_interval(secs => :lease)
                         WHERE o.id IN (SELECT id FROM ops_outbox
                                         WHERE sent_at IS NULL AND next_attempt_at <= now() AND attempts < :max
                                           AND concat_ws(':', sink, target) IN (:keys)
                                         ORDER BY id LIMIT :limit FOR UPDATE SKIP LOCKED)
                        RETURNING o.id, o.sink, o.target, o.payload::text AS payload, o.attempts""")
                .param("lease", LEASE.toSeconds())
                .param("max", MAX_ATTEMPTS)
                .param("keys", keys)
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
    /** 다시 보내도 안 되는 행(형식 오류 4xx): 바로 포기 */
    public void giveUp(List<Long> ids) {
        if (ids.isEmpty()) return;
        jdbc.sql("UPDATE ops_outbox SET attempts = :max WHERE id IN (:ids)")
                .param("max", MAX_ATTEMPTS)
                .param("ids", ids)
                .update();
    }

    public int purge() {
        return jdbc.sql("""
                        DELETE FROM ops_outbox
                         WHERE created_at < now() - interval '7 days'
                           AND (sent_at IS NOT NULL OR attempts >= :max)""").param("max", MAX_ATTEMPTS).update();
    }
}
