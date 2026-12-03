package com.capsule.relation.repository;

import com.capsule.relation.domain.RelationLog;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface RelationLogRepository extends JpaRepository<RelationLog, Long> {

    Optional<RelationLog> findByRelationIdAndRequestId(long relationId, UUID requestId);

    /** 실험실 테스트 계정 탭: 최근 변화 기록 */
    List<RelationLog> findTop30ByRelationIdOrderByIdDesc(long relationId);

    /** 이 시각 이후 대화로 오른 점수 합 (내려간 것은 빼지 않음): 하루 상한용 */
    @Query("select coalesce(sum(l.delta), 0) from RelationLog l where l.relationId = :relationId"
            + " and l.reason = 'CHAT' and l.delta > 0 and l.createdAt >= :since")
    int chatGainSince(long relationId, Instant since);
}
