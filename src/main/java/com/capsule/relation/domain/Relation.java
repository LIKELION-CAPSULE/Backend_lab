package com.capsule.relation.domain;

import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/** 행 생성·점수·시간·출석 갱신은 RelationRepository의 SQL로만 한다 (동시 갱신에 안전하게). 여기는 읽기만. */
@Entity
@Table(name = "user_character_relations")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Relation {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    private long userId;
    private long characterId;
    private int relationPoints;
    private int level;
    // 옛 칸 total_study_seconds · streak_days · last_study_date는 읽지도 쓰지도 않는다 (DB 기본값으로 채워짐, 지우는 마이그레이션은 따로)
    private int totalPresentSeconds;
    private Instant firstMetAt;
    private Instant lastMetAt;

    /** 심한 말을 받은 마지막 시각. 없으면 null */
    private Instant lastSevereAt;

    // 친밀도 (2026-11-23 5단계). 갱신은 RelationRepository.addIntimacy
    private int stage;
    private int creditedSeconds;
    private int totalConnectedSeconds;

    public int points() {
        return relationPoints;
    }
}
