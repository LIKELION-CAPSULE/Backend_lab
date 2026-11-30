package com.capsule.user.service;

import com.capsule.common.error.ApiException;
import com.capsule.common.error.CommonErrorCode;
import com.capsule.common.ratelimit.RateLimiter;
import java.time.Duration;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * 로그인 전에 부르는 메일 발송(인증번호 2 · 비밀번호 재설정 25)의 요청 제한 (2026-12-01 보안 리뷰).
 * 같은 이메일 1분 1번에 더해 이메일 24시간 한도와 접속 주소 1시간 한도(두 메일 합산)를 둔다.
 * 이메일을 바꿔 가며 보내는 메일 폭탄 · 발송 비용(Brevo 일일 한도) 소모를 막는다. 넘으면 429 TOO_MANY_REQUESTS
 */
@Component
@RequiredArgsConstructor
public class MailLimits {

    static final int ADDRESS_PER_HOUR = 20;
    static final int VERIFICATION_PER_DAY = 10;
    static final int RESET_PER_DAY = 5;
    private static final Duration MINUTE = Duration.ofMinutes(1);
    private static final Duration HOUR = Duration.ofHours(1);
    private static final Duration DAY = Duration.ofHours(24);

    private final RateLimiter rateLimiter;

    /** 인증번호(2). 메일을 못 보냈을 때 다시 바로 보낼 수 있게 1분 키를 돌려준다 */
    public String verification(String email, String address) {
        return acquire("email-verification", email, address, VERIFICATION_PER_DAY);
    }

    /** 비밀번호 재설정(25). 가입 여부와 상관없이 같은 제한 */
    public void passwordReset(String email, String address) {
        acquire("password-reset", email, address, RESET_PER_DAY);
    }

    /** 1분 키만 되돌린다 (메일 발송 실패. 하루 · 주소 한도는 그대로 쓴 것으로) */
    public void releaseMinute(String minuteKey) {
        rateLimiter.reset(minuteKey);
    }

    private String acquire(String kind, String email, String address, int perDay) {
        String minuteKey = "rl:" + kind + ":" + email; // 예전 키 이름 그대로 (배포 중 겹쳐도 같은 창)
        if (!rateLimiter.tryAcquire("rl:mail-address:" + address, ADDRESS_PER_HOUR, HOUR)
                || !rateLimiter.tryAcquire(minuteKey, 1, MINUTE)
                || !rateLimiter.tryAcquire("rl:" + kind + "-day:" + email, perDay, DAY)) {
            throw new ApiException(CommonErrorCode.TOO_MANY_REQUESTS);
        }
        return minuteKey;
    }
}
