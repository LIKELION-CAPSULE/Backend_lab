package com.capsule.session.service;

import com.capsule.common.time.ClockConfig;
import java.time.Instant;
import java.time.LocalDate;

/**
 * 하루는 한국 시간 0시에 바뀐다 (api.md 16 '하루 기준', 2026-12-01 오전 5시 → 0시). 홈 오늘 시간 · 청소년 3시간 · 내 기록(38)이 같이 쓴다
 */
public final class ConnectionDay {

    private ConnectionDay() {}

    /** 이 시각이 속한 한국 날짜 */
    public static LocalDate dayOf(Instant at) {
        return at.atZone(ClockConfig.KST).toLocalDate();
    }

    /** 그날이 시작하는 시각 (그날 0시 KST) */
    public static Instant startOf(LocalDate day) {
        return day.atStartOfDay(ClockConfig.KST).toInstant();
    }
}
