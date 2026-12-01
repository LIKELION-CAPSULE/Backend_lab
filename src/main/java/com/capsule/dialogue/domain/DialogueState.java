package com.capsule.dialogue.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/**
 * 한 연결의 대화 상태 (파이프라인 v10, ADR 0056): 화제 상태 · 마지막 질문 · 그만 꺼낼 낱말 · 최근 행동 · 상대 기분 · 꺼내 둔 얘기.
 * 모델에는 가지 않고 코드 · 결정 모델만 읽는다. 연결이 끝나면 지운다 (상태는 한 연결 안의 것)
 */
@Entity
@Table(name = "dialogue_states")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class DialogueState {

    @Id
    @Column(name = "connection_id")
    private long sessionId;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(columnDefinition = "jsonb")
    private String state;

    private Instant updatedAt;

    public DialogueState(long sessionId, String state, Instant now) {
        this.sessionId = sessionId;
        this.state = state;
        this.updatedAt = now;
    }

    public void update(String state, Instant now) {
        this.state = state;
        this.updatedAt = now;
    }
}
