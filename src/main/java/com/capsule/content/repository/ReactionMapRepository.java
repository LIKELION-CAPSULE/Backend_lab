package com.capsule.content.repository;

import com.capsule.content.domain.ReactionMap;
import java.util.List;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

/** 모션 · 표정은 같이 읽는다 (EAGER라 따로 읽으면 행마다 쿼리 2개, 답장 저장 · 음성 조각마다 불림) */
public interface ReactionMapRepository extends JpaRepository<ReactionMap, Long> {

    @EntityGraph(attributePaths = {"motion", "expression"})
    List<ReactionMap> findByModelIdAndTriggerTypeAndIntensity(long modelId, String triggerType, short intensity);

    @EntityGraph(attributePaths = {"motion", "expression"})
    List<ReactionMap> findByModelIdAndTriggerTypeAndIntensityIsNull(long modelId, String triggerType);
}
