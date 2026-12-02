package com.capsule.relation.dto;

import com.capsule.relation.api.RelationTypes.RelationView;
import java.time.Instant;
import java.util.List;

/** 흐름 테스트 상태판: 지금 관계 + 친밀도 단계(에피소드 해금 기준) + 최근 호감도 변화 기록 (최근 것부터) */
public record RelationLabView(RelationView relation, int intimacyStage, List<LogLine> logs) {

    public record LogLine(String reason, String signal, int delta, Long sessionId, Instant createdAt) {}

    /** 테스트 계정 탭의 최근 연결 목록 한 줄 (intimacyStage = 저장된 친밀도 단계) */
    public record Recent(long userId, String nickname, long characterId, int intimacyStage, Instant lastMetAt) {}
}
