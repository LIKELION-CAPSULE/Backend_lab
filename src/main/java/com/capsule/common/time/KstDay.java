package com.capsule.common.time;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;

/**
 * '하루'는 한국 시간 0시에 바뀐다 (api.md 16 '하루 기준', 2026-12-01 오전 5시 → 0시). 모듈마다 따로 계산하면 기준을 바꿀 때
 * 한 곳을 놓치므로 여기 하나만 둔다. 출석 크레딧 소멸(다음 날 오전 5시)은 하루 기준이 아니라 credit이 따로 정한다
 */
public final class KstDay {

    private KstDay() {}

    /** 이 시각이 속한 한국 날짜 */
    public static LocalDate dayOf(Instant at) {
        return at.atZone(ClockConfig.KST).toLocalDate();
    }

    /** 그날이 시작하는 시각 (그날 0시 KST) */
    public static Instant startOf(LocalDate day) {
        return day.atStartOfDay(ClockConfig.KST).toInstant();
    }

    public static LocalDate today(Clock clock) {
        return dayOf(clock.instant());
    }

    /** 오늘이 시작한 시각 */
    public static Instant todayStart(Clock clock) {
        return startOf(today(clock));
    }
}
