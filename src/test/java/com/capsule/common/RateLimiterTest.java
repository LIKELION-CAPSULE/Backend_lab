package com.capsule.common;

import static org.assertj.core.api.Assertions.assertThat;

import com.capsule.TestcontainersConfiguration;
import com.capsule.common.ratelimit.RateLimiter;
import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.test.context.ActiveProfiles;

@SpringBootTest
@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
class RateLimiterTest {

    @Autowired
    RateLimiter limiter;

    @Autowired
    StringRedisTemplate redis;

    @Test
    void aKeyLeftWithoutExpiryHealsOnceItBlocks() {
        // 첫 EXPIRE가 실패해 유효 시간 없이 남은 키 (Redis 타임아웃): 막히는 순간 유효 시간을 다시 건다
        String key = "rate:test:" + System.nanoTime();
        redis.opsForValue().set(key, "3");
        assertThat(limiter.tryAcquire(key, 3, Duration.ofMinutes(1))).isFalse();
        assertThat(redis.getExpire(key)).isPositive();
        redis.delete(key);
    }
}
