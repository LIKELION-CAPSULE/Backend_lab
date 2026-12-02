package com.capsule.content.repository;

import com.capsule.content.domain.CharacterOutfit;
import java.util.List;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

public interface CharacterOutfitRepository extends JpaRepository<CharacterOutfit, Long> {

    /** 이 메이트의 활성 의상, 정렬 순서. 모델은 같이 읽는다 (의상마다 따로 읽지 않게) */
    @EntityGraph(attributePaths = "model")
    List<CharacterOutfit> findByCharacterIdAndIsActiveTrueOrderBySortOrderAscIdAsc(long characterId);
}
