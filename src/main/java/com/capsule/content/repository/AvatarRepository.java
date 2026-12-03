package com.capsule.content.repository;

import com.capsule.content.domain.Avatar;
import java.util.List;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

public interface AvatarRepository extends JpaRepository<Avatar, Long> {

    /** 모델은 같이 읽는다 (아바타마다 따로 읽지 않게) */
    @EntityGraph(attributePaths = "model")
    List<Avatar> findByIsActiveTrueOrderBySortOrderAscIdAsc();
}
