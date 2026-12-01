package com.capsule.user.repository;

import com.capsule.user.dto.ConsentRecord;
import com.capsule.user.dto.TermVersion;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * terms, term_versions, user_terms. 읽기와 동의 기록(추가만)뿐이라 엔티티 없이 SQL로 둔다. 동의 변경(api.md 57) 때 users 행을 확인 · 잠그는
 * 것도 여기 둔다
 */
@Repository
@RequiredArgsConstructor
public class TermsRepository {

    private final JdbcClient jdbc;

    /** 약관마다 시행일이 지난 버전 중 가장 높은 것, 표시 순서대로 */
    public List<TermVersion> latestVersions(Instant now) {
        return jdbc.sql("""
                        SELECT term_version_id, code, name, required, content FROM (
                            SELECT DISTINCT ON (t.id)
                                   v.id AS term_version_id, t.code, t.name, t.is_required AS required, v.content,
                                   t.sort_order
                            FROM terms t JOIN term_versions v ON v.term_id = t.id
                            WHERE v.effective_at <= :now
                            ORDER BY t.id, v.version DESC
                        ) latest
                        ORDER BY sort_order, code
                        """)
                .param("now", OffsetDateTime.ofInstant(now, ZoneOffset.UTC))
                .query(TermVersion.class)
                .list();
    }

    public void recordAgreements(long userId, Collection<Long> termVersionIds) {
        for (long termVersionId : termVersionIds) {
            jdbc.sql("INSERT INTO user_terms (user_id, term_version_id, agreed) VALUES (?, ?, true)")
                    .params(userId, termVersionId)
                    .update();
        }
    }

    /** api.md 56 · 57: 약관 code → 그 약관(어느 버전이든)의 user_terms 마지막 행. 기록이 없는 약관은 빠진다 */
    public Map<String, ConsentRecord> lastRecords(long userId) {
        return jdbc
                .sql("""
                        SELECT DISTINCT ON (v.term_id) t.code, ut.term_version_id, ut.agreed, ut.created_at
                        FROM user_terms ut
                        JOIN term_versions v ON v.id = ut.term_version_id
                        JOIN terms t ON t.id = v.term_id
                        WHERE ut.user_id = :userId
                        ORDER BY v.term_id, ut.id DESC
                        """)
                .param("userId", userId)
                .query((rs, n) -> new ConsentRecord(
                        rs.getString("code"),
                        rs.getLong("term_version_id"),
                        rs.getBoolean("agreed"),
                        rs.getObject("created_at", OffsetDateTime.class).toInstant()))
                .stream()
                .collect(Collectors.toMap(ConsentRecord::code, r -> r));
    }

    /** api.md 57: 동의 · 철회 한 행 추가 (수정 · 삭제 없음) */
    public ConsentRecord record(long userId, String code, long termVersionId, boolean agreed) {
        OffsetDateTime createdAt = jdbc.sql("""
                        INSERT INTO user_terms (user_id, term_version_id, agreed) VALUES (?, ?, ?)
                        RETURNING created_at
                        """)
                .params(userId, termVersionId, agreed)
                .query(OffsetDateTime.class)
                .single();
        return new ConsentRecord(code, termVersionId, agreed, createdAt.toInstant());
    }

    /** 탈퇴하지 않은 사용자인지 (남은 액세스 토큰으로 부르면 401, 29와 같게) */
    public boolean isActiveUser(long userId) {
        return jdbc.sql("SELECT 1 FROM users WHERE id = ? AND withdrawn_at IS NULL")
                .param(userId)
                .query(Integer.class)
                .optional()
                .isPresent();
    }

    /**
     * 57: 같은 사용자의 동의 · 철회가 동시에 오면 차례로 (같은 상태 행이 두 번 쌓이지 않게) 사용자 행을 잠근다. FOR UPDATE가 아니라 NO KEY
     * UPDATE: 다른 테이블 INSERT가 FK로 거는 KEY SHARE와 부딪히지 않게 (ReferralRepository.lockUser와 같은 이유)
     */
    public boolean lockActiveUser(long userId) {
        return jdbc.sql("SELECT 1 FROM users WHERE id = ? AND withdrawn_at IS NULL FOR NO KEY UPDATE")
                .param(userId)
                .query(Integer.class)
                .optional()
                .isPresent();
    }
}
