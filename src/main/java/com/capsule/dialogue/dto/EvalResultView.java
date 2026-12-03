package com.capsule.dialogue.dto;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** @param judgeScores 심사 항목 → 점수 (항목 이름은 평가 기준 줄 앞의 이름). 심사 전 · 옛 형식이면 빈 맵 */
public record EvalResultView(
        long id,
        long caseId,
        String caseName,
        int repeatNo,
        UUID traceId,
        List<TranscriptTurn> transcript,
        BigDecimal judgeScore,
        Map<String, Double> judgeScores,
        String judgeNote,
        Integer humanScore,
        String humanNote,
        int latencyMs,
        BigDecimal costUsd,
        String error,
        Instant createdAt) {}
