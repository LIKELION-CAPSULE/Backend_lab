package com.capsule.content.repository;

import com.capsule.content.domain.CharacterEntity;
import java.util.List;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

public interface CharacterRepository extends JpaRepository<CharacterEntity, Long> {

    /** 모델은 같이 읽는다 (메이트마다 따로 읽지 않게) */
    @EntityGraph(attributePaths = "model")
    List<CharacterEntity> findByIsActiveTrueOrderBySortOrderAscIdAsc();
}
