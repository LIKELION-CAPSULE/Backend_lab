package com.capsule.dialogue.domain;

import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/** 캐릭터가 사용자에 대해 아는 사실 한 줄 (최대 20개, MemoryKeeper가 관리) */
@Entity
@Table(name = "character_memories")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class CharacterMemory {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    private long userId;
    private long characterId;
    private String content;
    private UUID sourceRequestId;
    private Instant createdAt;
    private Instant updatedAt;
    /** PROFILE(늘 넣음) · EVENT(키워드가 걸릴 때만) · THREAD(다음 연결 첫 대화에) (ADR 0037) */
    private String kind = PROFILE;
    /** 쉼표로 나눈 낱말: 사용자 말에 하나라도 있으면 꺼낸다 */
    private String keywords = "";
    /** 1(사소) ~ 3(잊으면 서운할 것) */
    private int importance = 2;

    public static final String PROFILE = "PROFILE";
    public static final String EVENT = "EVENT";
    public static final String THREAD = "THREAD";

    public CharacterMemory(long userId, long characterId, String content, UUID sourceRequestId, Instant now) {
        this.userId = userId;
        this.characterId = characterId;
        this.content = content;
        this.sourceRequestId = sourceRequestId;
        this.createdAt = now;
        this.updatedAt = now;
    }

    public void rewrite(String content, UUID sourceRequestId, Instant now) {
        this.content = content;
        this.sourceRequestId = sourceRequestId;
        this.updatedAt = now;
    }

    public CharacterMemory tagged(String kind, String keywords, int importance) {
        this.kind = kind;
        this.keywords = keywords;
        this.importance = importance;
        return this;
    }
}
