package com.capsule.common.ratelimit;

import java.time.Duration;
import lombok.RequiredArgsConstructor;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

/** Redis 요청 횟수 제한. 예: 인증번호 1분 1번, 메시지 1분 30번. */
@Component
@RequiredArgsConstructor
public class RateLimiter {

    private final StringRedisTemplate redis;

    /**
     * window 안에서 max번까지 true, 넘으면 false.
     * ponytail: 고정 창(INCR + 첫 요청에 EXPIRE). 창 경계에서 최대 2배까지 통과함. 더 엄격해야 하면 슬라이딩 창으로.
     */
    public boolean tryAcquire(String key, int max, Duration window) {
        Long count = redis.opsForValue().increment(key);
        if (count == null) return false;
        if (count == 1) {
            redis.expire(key, window);
        } else if (count > max && redis.getExpire(key) == -1) {
            // 첫 EXPIRE가 실패(Redis 타임아웃 등)해 유효 시간 없이 남은 키: 다시 건다. 안 그러면 그 키는 영원히 막힌다
            redis.expire(key, window);
        }
        return count <= max;
    }

    public void reset(String key) {
        redis.delete(key);
    }
}
