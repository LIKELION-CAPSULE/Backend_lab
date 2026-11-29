package com.capsule.credit.dto;

/** api.md 53 오늘 출석하기. credits는 33과 같은 모양 */
public record CheckInResponse(int granted, int cycleDay, CreditSummaryResponse credits) {}
