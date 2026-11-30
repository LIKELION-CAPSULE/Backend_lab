package com.capsule.credit.api;

import java.time.Instant;

/** credit 모듈이 내보내는 DTO (api.md 33 Credits, ADR 0031) */
public final class CreditTypes {

    private CreditTypes() {}

    /**
     * 크레딧 요약 (8 · 16 · 33이 같은 모양).
     *
     * @param todayRemaining 지금 쓸 수 있는 양 = 출석분 + 초대분 + 운영 지급분
     * @param attendanceExpiresAt 남은 출석분 중 가장 먼저 사라지는 시각 (받은 다음 날 오전 5시). 남은 출석분이 없으면 지금 받으면 사라질 시각
     * @param low 100 미만
     * @param exhausted 0
     * @param attendanceGrantedNow 이 요청에서 오늘 출석분을 방금 지급했으면 true (SCR-39 출석 토스트, 2026-11-23). 지금은 53 응답에서만
     * @param businessBalance 운영 지급분 남은 양 (2026-11-29, ADR 0049)
     */
    public record Credits(
            int todayRemaining,
            int attendanceRemaining,
            Instant attendanceExpiresAt,
            int inviteBalance,
            boolean low,
            boolean exhausted,
            boolean attendanceGrantedNow,
            int businessBalance) {

        /** 확장 전 모양 (운영 지급분 없음). 다른 모듈 테스트가 쓰던 생성자를 깨지 않으려고 남긴다 */
        public Credits(
                int todayRemaining,
                int attendanceRemaining,
                Instant attendanceExpiresAt,
                int inviteBalance,
                boolean low,
                boolean exhausted,
                boolean attendanceGrantedNow) {
            this(
                    todayRemaining,
                    attendanceRemaining,
                    attendanceExpiresAt,
                    inviteBalance,
                    low,
                    exhausted,
                    attendanceGrantedNow,
                    0);
        }

        /** 확장 전 모양 (출석 지급 표시 없음). 다른 모듈 테스트가 쓰던 생성자를 깨지 않으려고 남긴다 */
        public Credits(
                int todayRemaining,
                int attendanceRemaining,
                Instant attendanceExpiresAt,
                int inviteBalance,
                boolean low,
                boolean exhausted) {
            this(todayRemaining, attendanceRemaining, attendanceExpiresAt, inviteBalance, low, exhausted, false);
        }
    }

    /**
     * 차감 결과.
     *
     * @param spent 차감했으면 true (같은 요청을 다시 보내도 true). 모자라면 false이고 아무것도 바뀌지 않음
     */
    public record SpendResult(boolean spent, Credits credits) {}
}
