package com.capsule.ops.service;

import com.capsule.common.time.ClockConfig;
import com.capsule.ops.config.OpsProperties;
import com.capsule.ops.repository.OutboxRepository;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

/**
 * 셈과 Slack 알림 (ADR 0056, analytics.md 'Slack 알림'). 셈은 Redis라 서버가 여러 대여도 하나로 센다.
 * Redis · DB가 안 돼도 업무를 막지 않는다: 실패는 로그만 (이벤트를 받는 쪽이 업무 트랜잭션 안이라)
 */
@Service
@RequiredArgsConstructor
public class OpsSignals {

    private static final Logger log = LoggerFactory.getLogger(OpsSignals.class);

    /** 급증을 세는 창 */
    static final Duration WINDOW = Duration.ofMinutes(5);
    /** 같은 급증 알림의 쉬는 시간 */
    static final Duration COOLDOWN = Duration.ofMinutes(30);

    /** 급증 신호 이름 → 5분 창 기준 (analytics.md 표와 같게) */
    static final Map<String, Integer> THRESHOLDS = Map.of(
            "server-error", 20,
            "fallback", 10,
            "voice-failed", 10,
            "memory-skipped", 5);

    private static final Map<String, String> TITLES = Map.of(
            "server-error", "서버 오류(5xx) 급증",
            "fallback", "LLM 대체 대사 급증 (답장을 LLM이 못 씀)",
            "voice-failed", "음성 실패 급증 (공급자 오류 · 동시 요청 자리 없음)",
            "memory-skipped", "기억 정리 밀림 (자리를 못 얻어 건너뜀)");

    private final StringRedisTemplate redis;
    private final OutboxRepository outbox;
    private final OpsProperties props;
    private final Clock clock;

    /** 급증 신호 하나. 5분 창 안에서 기준에 닿는 순간 한 번 #장애 (쉬는 시간 30분) */
    public void count(String signal) {
        Integer threshold = THRESHOLDS.get(signal);
        if (threshold == null) return;
        try {
            long bucket = clock.millis() / WINDOW.toMillis();
            String key = "ops:sig:" + signal + ":" + bucket;
            Long n = redis.opsForValue().increment(key);
            if (n != null && n == 1) redis.expire(key, WINDOW.multipliedBy(2));
            if (n != null && n == threshold.longValue())
                alertOnce(
                        OpsProperties.ALERTS,
                        "surge:" + signal,
                        COOLDOWN,
                        ":rotating_light: " + TITLES.get(signal) + ": 5분 동안 " + n + "번 이상");
        } catch (RuntimeException e) {
            log.warn("운영 신호 셈 실패 ({}): {}", signal, e.toString());
        }
    }

    /** 오늘(KST) 셈에 더한다. 어제 요약(OpsDigest)이 읽는다. 3일 뒤 사라짐 */
    public long addToday(String metric, long amount) {
        try {
            String key = dayKey(LocalDate.now(clock.withZone(ClockConfig.KST)), metric);
            Long n = redis.opsForValue().increment(key, amount);
            if (n != null && n == amount) redis.expire(key, Duration.ofDays(3));
            return n == null ? 0 : n;
        } catch (RuntimeException e) {
            log.warn("운영 신호 하루 셈 실패 ({}): {}", metric, e.toString());
            return 0;
        }
    }

    public long day(LocalDate day, String metric) {
        String v = redis.opsForValue().get(dayKey(day, metric));
        return v == null ? 0 : Long.parseLong(v);
    }

    static String dayKey(LocalDate day, String metric) {
        return "ops:day:" + day + ":" + metric;
    }

    /** 채널에 알림 한 줄 (웹훅이 비면 안 보냄) */
    public void alert(String channel, String text) {
        if (!props.slack().on(channel)) return;
        try {
            outbox.add("SLACK", channel, com.capsule.ops.client.SlackClient.payload(text));
        } catch (RuntimeException e) {
            log.warn("Slack 알림 쌓기 실패 ({}): {}", channel, e.toString());
        }
    }

    /** key마다 cooldown 안에 한 번만 */
    public void alertOnce(String channel, String key, Duration cooldown, String text) {
        if (!props.slack().on(channel)) return;
        try {
            if (Boolean.TRUE.equals(redis.opsForValue().setIfAbsent("ops:cool:" + key, "1", cooldown)))
                alert(channel, text);
        } catch (RuntimeException e) {
            log.warn("Slack 알림 쉬는 시간 확인 실패 ({}): {}", key, e.toString());
        }
    }
}
