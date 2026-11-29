package com.capsule.dialogue.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/** 지난 세션 하나의 흐름 카드 (연결을 끊을 때 한 번 쓰고 고치지 않음. 최근 몇 장만 남김) */
@Entity
@Table(name = "conversation_recaps")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class ConversationRecap {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    private long conversationId;

    @Column(name = "connection_id") // 2026-11-23 세션 → 연결. 자바 이름은 그대로
    private long sessionId;

    private String content;
    private Instant createdAt;

    public ConversationRecap(long conversationId, long sessionId, String content, Instant now) {
        this.conversationId = conversationId;
        this.sessionId = sessionId;
        this.content = content;
        this.createdAt = now;
    }
}
