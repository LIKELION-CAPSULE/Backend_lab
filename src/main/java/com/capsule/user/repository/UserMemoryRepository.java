package com.capsule.user.repository;

import com.capsule.user.domain.UserMemory;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

/** 옛 일정(user_memories). 저장 · 조회 · 대화 반영은 모두 없어졌고 탈퇴 때 지우기만 한다 (테이블 삭제는 따로) */
public interface UserMemoryRepository extends JpaRepository<UserMemory, Long> {

    @Modifying
    @Query("delete from UserMemory m where m.userId = :userId")
    void deleteByUserId(long userId);
}
