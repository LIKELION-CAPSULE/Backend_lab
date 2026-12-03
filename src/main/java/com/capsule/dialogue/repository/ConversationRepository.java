package com.capsule.dialogue.repository;

import com.capsule.dialogue.domain.Conversation;
import java.time.Instant;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.transaction.annotation.Transactional;

public interface ConversationRepository extends JpaRepository<Conversation, Long> {

    Optional<Conversation> findByUserIdAndCharacterId(long userId, long characterId);

    @Transactional // 메시지 전송은 LLM을 트랜잭션 밖에서 부르려고 트랜잭션 없이 시작한다
    @Modifying
    @Query(value = """
            INSERT INTO conversations (user_id, character_id, created_at)
            VALUES (:userId, :characterId, :now)
            ON CONFLICT (user_id, character_id) DO NOTHING""", nativeQuery = true)
    void insertIfAbsent(long userId, long characterId, Instant now);

    /** 처음 대화면 만든다. 같은 사용자의 첫 대화가 동시에 와도 ON CONFLICT로 한 행만 */
    default Conversation getOrCreate(long userId, long characterId, Instant now) {
        return findByUserIdAndCharacterId(userId, characterId).orElseGet(() -> {
            insertIfAbsent(userId, characterId, now);
            return findByUserIdAndCharacterId(userId, characterId).orElseThrow();
        });
    }

    /** 회원 탈퇴. chat_messages · conversation_recaps는 DB의 ON DELETE CASCADE로 같이 지워진다 */
    @Modifying
    @Query("delete from Conversation c where c.userId = :userId")
    void deleteByUserId(long userId);
}
