package com.capsule.user.service;

import com.capsule.common.error.ApiException;
import com.capsule.common.error.CommonErrorCode;
import com.capsule.common.ratelimit.RateLimiter;
import com.capsule.user.domain.UserErrorCode;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

/**
 * 이메일 로그인 잠금 · 요청 제한 (api.md 5 '잠금 · 요청 제한', 2026-12-01 보안 리뷰).
 * - (이메일, 접속 주소) 5번 틀리면 그 주소에서만 10분 잠금: 남이 내 이메일로 틀려도 내 기기는 막히지 않게
 * - 이메일 하나를 여러 주소에서 합쳐 1시간 30번 틀리면 그 이메일 10분 잠금: 주소를 바꿔 가며 맞혀 보기
 * - 접속 주소 하나의 로그인 시도 1분 20번: 이메일을 바꿔 가며 맞혀 보기(credential stuffing)
 * 잠긴 주소는 이메일별 집합에 남겨 두어, 비밀번호 재설정(26)이 그 이메일의 잠금을 모두 풀 수 있게 한다
 */
@Component
@RequiredArgsConstructor
public class LoginGuard {

    static final Duration LOCK = Duration.ofMinutes(10); // 2026-11-23 5 → 10분 (피그마 SCR-51 AU-1 초안)
    static final int MAX_FAILURES = 5;
    static final int EMAIL_MAX_FAILURES = 30;
    static final Duration EMAIL_FAILURE_WINDOW = Duration.ofHours(1);
    static final int ADDRESS_MAX_ATTEMPTS = 20;
    static final Duration ADDRESS_WINDOW = Duration.ofMinutes(1);

    private final StringRedisTemplate redis;
    private final RateLimiter rateLimiter;

    /** 비밀번호를 보기 전에. 주소 한도를 넘으면 429 TOO_MANY_REQUESTS, 잠겨 있으면 429 LOGIN_LOCKED */
    public void beforeAttempt(String email, String address) {
        if (!rateLimiter.tryAcquire("rl:login-address:" + address, ADDRESS_MAX_ATTEMPTS, ADDRESS_WINDOW)) {
            throw new ApiException(CommonErrorCode.TOO_MANY_REQUESTS);
        }
        if (Boolean.TRUE.equals(redis.hasKey(emailLockKey(email)))
                || Boolean.TRUE.equals(redis.hasKey(lockKey(email, address)))) {
            throw new ApiException(UserErrorCode.LOGIN_LOCKED);
        }
    }

    /** 틀렸을 때. 이번에 잠기면 LOGIN_LOCKED, 아니면 INVALID_CREDENTIALS를 던진다 */
    public ApiException failed(String email, String address) {
        boolean emailLocked =
                !rateLimiter.tryAcquire(emailFailKey(email), EMAIL_MAX_FAILURES - 1, EMAIL_FAILURE_WINDOW);
        if (emailLocked) {
            rateLimiter.reset(emailFailKey(email));
            redis.opsForValue().set(emailLockKey(email), "1", LOCK);
        }
        // ponytail: 실패 횟수 창 = 잠금 시간(10분). 명세에 창 길이가 없음
        boolean addressLocked = !rateLimiter.tryAcquire(failKey(email, address), MAX_FAILURES - 1, LOCK);
        if (addressLocked) {
            rateLimiter.reset(failKey(email, address));
            redis.opsForValue().set(lockKey(email, address), "1", LOCK);
            redis.opsForSet().add(lockedAddressesKey(email), address);
            redis.expire(lockedAddressesKey(email), LOCK);
        }
        return new ApiException(
                emailLocked || addressLocked ? UserErrorCode.LOGIN_LOCKED : UserErrorCode.INVALID_CREDENTIALS);
    }

    /** 맞았을 때: 그 이메일의 틀린 횟수를 지운다 */
    public void succeeded(String email, String address) {
        redis.delete(List.of(failKey(email, address), emailFailKey(email)));
    }

    /** 비밀번호 재설정(26) 뒤: 그 이메일의 잠금 · 틀린 횟수를 주소와 상관없이 모두 지운다 */
    public void unlock(String email) {
        List<String> keys =
                new ArrayList<>(List.of(emailLockKey(email), emailFailKey(email), lockedAddressesKey(email)));
        Set<String> addresses = redis.opsForSet().members(lockedAddressesKey(email));
        if (addresses != null) {
            addresses.forEach(a -> keys.addAll(List.of(lockKey(email, a), failKey(email, a))));
        }
        redis.delete(keys);
    }

    /*
     * 주소별 키는 이메일 전체 키(auth:login-lock: · auth:login-fail:, 예전 이름 그대로)와 접두사를 따로 쓰고 주소를 앞에 둔다.
     * 같은 접두사에 이메일|주소를 붙이면, 이메일 칸에 "피해자이메일|피해자주소"를 넣어 피해자의 주소별 키를 대신 올릴 수 있다
     * (이메일은 로그인에서 형식 검사를 하지 않고 '|'도 들어갈 수 있음). 주소는 IP라 '|'가 없다
     */
    private static String lockKey(String email, String address) {
        return "auth:login-addr-lock:" + address + "|" + email;
    }

    private static String failKey(String email, String address) {
        return "auth:login-addr-fail:" + address + "|" + email;
    }

    private static String lockedAddressesKey(String email) {
        return "auth:login-locked-addresses:" + email;
    }

    private static String emailLockKey(String email) {
        return "auth:login-lock:" + email;
    }

    private static String emailFailKey(String email) {
        return "auth:login-fail:" + email;
    }
}
