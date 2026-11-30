package com.capsule.credit.dto;

/**
 * 운영 지급 요청 (ADR 0049)
 *
 * @param userId 받을 사용자 (users.id)
 * @param amount 1 ~ 1,000,000
 * @param reason 왜 주는지 (운영 기록에만, 1~200자)
 * @param grantedBy 누가 주는지 (1~50자)
 */
public record BusinessGrantRequest(Long userId, Integer amount, String reason, String grantedBy) {

    public static final int MAX_AMOUNT = 1_000_000;

    public boolean valid() {
        return userId != null
                && amount != null
                && amount > 0
                && amount <= MAX_AMOUNT
                && reason != null
                && !reason.isBlank()
                && reason.length() <= 200
                && grantedBy != null
                && !grantedBy.isBlank()
                && grantedBy.length() <= 50;
    }
}
