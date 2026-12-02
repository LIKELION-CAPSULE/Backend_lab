package com.capsule.relation.dto;

/**
 * 테스트 계정의 호감도 · 친밀도 맞추기. null인 칸은 그대로 둔다.
 *
 * @param points 호감도 0~100 (넘으면 잘림)
 * @param sessionId 점수 기록(ADJUST)을 붙일 연결 id. 없어도 된다
 * @param intimacyStage 친밀도 단계 1~5 (에피소드 해금 테스트, 12/2). 누적 인정 시간을 그 단계 시작값으로
 */
public record RelationAdjustRequest(Integer points, Long sessionId, Integer intimacyStage) {}
