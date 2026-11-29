package com.capsule.credit.dto;

/** api.md 52 출석 상태 */
public record AttendanceResponse(
        boolean checkedToday, int cycleDay, int totalDays, int cycleLength, int rewardPerDay) {}
