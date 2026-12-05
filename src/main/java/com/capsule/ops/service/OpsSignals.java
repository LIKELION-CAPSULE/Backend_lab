package com.capsule.ops.service;

import com.capsule.common.time.ClockConfig;
import com.capsule.ops.config.OpsProperties;
import com.capsule.ops.repository.OutboxRepository;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * 셈과 Slack 알림 (ADR 0056, analytics.md 'Slack 알림'). 셈은 Redis라 서버가 여러 대여도 하나로 센다.
 * 모든 일은 업무가 커밋된 뒤 따로(가상 스레드) 돈다: Redis가 느리거나 죽어도 업무 트랜잭션 · 요청 스레드를 붙잡지 않고,
 * 롤백된 일은 세지 않는다 (리뷰 2026-12-01: 트랜잭션 안의 Redis 호출이 잠금 · DB 연결을 쥔 채 기다릴 수 있었다)
 */
@Service
public class OpsSignals {

    private static final Logger log = LoggerFactory.getLogger(OpsSignals.class);
    private static final java.util.concurrent.atomic.AtomicLong lastWarn = new java.util.concurrent.atomic.AtomicLong();

    private static final ExecutorService THREADS = Executors.newVirtualThreadPerTaskExecutor();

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
    /** false면 그 자리에서 바로 (테스트) */
    private final boolean async;

    public OpsSignals(
            StringRedisTemplate redis,
            OutboxRepository outbox,
            OpsProperties props,
            Clock clock,
            @Value("${capsule.ops.async:true}") boolean async) {
        this.redis = redis;
        this.outbox = outbox;
        this.props = props;
        this.clock = clock;
        this.async = async;
    }

    /** 커밋 뒤에 (트랜잭션 밖이면 바로) 따로 돈다. 롤백되면 안 돈다 */
    void later(Runnable work) {
        Runnable safe = () -> {
            try {
                work.run();
            } catch (RuntimeException e) {
                // Redis 장애 중에는 요청마다 실패한다: 로그는 1분에 한 줄만
                long now = System.currentTimeMillis(), prev = lastWarn.get();
                if (now - prev >= 60_000 && lastWarn.compareAndSet(prev, now))
                    log.warn("운영 신호 실패 (업무에는 영향 없음, 1분에 한 번만 남김): {}", e.toString());
            }
        };
        // 늘 다른 스레드에서: 커밋 직후(afterCommit)엔 끝난 트랜잭션 자원이 아직 묶여 있어 그 자리에서 쓴 행은 커밋되지 않는다.
        // 테스트(async=false)는 끝날 때까지 기다린다
        Runnable start = () -> {
            var f = THREADS.submit(safe);
            if (!async) {
                try {
                    f.get();
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                } catch (java.util.concurrent.ExecutionException e) {
                    log.warn("운영 신호 실패: {}", e.toString());
                }
            }
        };
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    start.run();
                }
            });
        } else start.run();
    }

    /** 비율로 보는 신호 → (분모 신호, 최소 비율). 건수만 보면 규모가 커질수록 늘 울린다 (analytics.md, 2026-12-01) */
    record Rate(String total, double min) {}

    static final Map<String, Rate> RATES = Map.of(
            "server-error", new Rate("requests", 0.02),
            "fallback", new Rate("messages", 0.10));

    /**
     * 급증 신호 하나. 5분 창 안에서 건수 기준에 닿고, 비율 신호면 분모 대비 비율도 넘으면 한 번 #장애 (쉬는 시간 30분).
     * 비율 신호는 기준을 넘은 뒤 매번 비율을 다시 본다 (처음엔 낮았다가 나중에 넘을 수 있어서)
     */
    public void count(String signal) {
        Integer threshold = THRESHOLDS.get(signal);
        if (threshold == null) return;
        later(() -> {
            long n = incr(signal);
            Rate rate = RATES.get(signal);
            boolean over = rate == null
                    ? n == threshold.longValue()
                    : n >= threshold && n >= rate.min() * Math.max(1, window(rate.total()));
            if (over)
                once(
                        OpsProperties.ALERTS,
                        "surge:" + signal,
                        COOLDOWN,
                        ":rotating_light: " + TITLES.get(signal) + ": 5분 동안 " + n + "번"
                                + (rate == null ? " 이상" : " (" + rate.total() + " " + window(rate.total()) + "건 중)"));
        });
    }

    /** 비율의 분모 (요청 · 답장 수). 5분 창으로 센다 */
    public void total(String name) {
        later(() -> incr(name));
    }

    private long incr(String name) {
        String key = "ops:sig:" + name + ":" + clock.millis() / WINDOW.toMillis();
        Long n = redis.opsForValue().increment(key);
        if (n != null && n == 1) redis.expire(key, WINDOW.multipliedBy(2));
        return n == null ? 0 : n;
    }

    private long window(String name) {
        String v = redis.opsForValue().get("ops:sig:" + name + ":" + clock.millis() / WINDOW.toMillis());
        return v == null ? 0 : Long.parseLong(v);
    }

    /** 첫 대화를 기다리는 새 가입자 (가입 7일 안만 센다) */
    private static final Duration NEW_USER = Duration.ofDays(7);

    /**
     * 새 가입: #운영-실시간에 오늘 몇 번째 · 전체 / 정원. 정원 90% · 100%에 닿으면 #장애에 한 번씩 (가입이 막히는 일, ADR 0060).
     * 전체 수는 커밋 뒤 따로 센다 (가입 트랜잭션에서 DB를 더 읽지 않게)
     */
    public void signedUp(long userId, String method, java.util.function.LongSupplier activeUsers, long cap) {
        later(() -> {
            long today = add("signups", 1);
            redis.opsForValue().set(newUserKey(userId), Long.toString(clock.millis()), NEW_USER);
            boolean capWatched = cap > 0 && props.slack().on(OpsProperties.ALERTS);
            if (!props.slack().on(OpsProperties.ACTIVITY) && !capWatched) return;
            long total = activeUsers.getAsLong();
            post(
                    OpsProperties.ACTIVITY,
                    ":tada: 새 가입 · " + ("KAKAO".equals(method) ? "카카오" : "이메일") + " · 오늘 " + today + "번째 · 전체 " + total
                            + (cap > 0 ? " / " + cap : "") + "명 (사용자 " + userId + ")");
            if (!capWatched) return;
            if (total >= cap)
                once(
                        OpsProperties.ALERTS,
                        "beta-full:" + cap,
                        Duration.ofDays(30),
                        ":no_entry: 베타 정원 " + cap + "명이 찼습니다. 새 가입은 403 BETA_FULL (늘리려면 CAPSULE_BETA_MAX_USERS)");
            else if (total * 10 >= cap * 9)
                once(
                        OpsProperties.ALERTS,
                        "beta-90:" + cap,
                        Duration.ofDays(30),
                        ":warning: 베타 정원의 90%: " + total + " / " + cap + "명");
        });
    }

    /** 답장 하나: 7일 안에 가입한 사용자의 첫 답장이면 오늘 '첫 대화'에 하나 (어제 요약에 나옴) */
    public void answered(long userId) {
        later(() -> {
            if (redis.opsForValue().getAndDelete(newUserKey(userId)) != null) add("first_chats", 1);
        });
    }

    private static String newUserKey(long userId) {
        return "ops:new-user:" + userId;
    }

    /**
     * 서버 오류 한 건 (#장애, analytics.md): 종류(예외 + 우리 코드 위치)마다 처음 한 번, 같은 종류 10분 쉼.
     * 예외 메시지는 보내지 않는다 (LLM 답 글 같은 대화 내용이 섞일 수 있다)
     *
     * @param where "500 POST /api/connections/{id}/messages" · "stream" 같은 자리
     */
    public void serverError(String where, Throwable error) {
        if (!props.slack().on(OpsProperties.ALERTS)) return;
        String kind = error == null ? "상태만 5xx" : error.getClass().getSimpleName() + " @ " + origin(error);
        alertOnce(
                OpsProperties.ALERTS,
                "error:" + kind,
                Duration.ofMinutes(10),
                ":x: 서버 오류 · " + where + " · " + kind + " (같은 오류는 10분 동안 다시 안 보냄, 자세한 건 Railway 로그)");
    }

    /** 맨 안쪽 원인에서 처음 나오는 우리 코드 자리 (파일:줄). 없으면 "?" */
    static String origin(Throwable e) {
        Throwable root = e;
        while (root.getCause() != null && root.getCause() != root) root = root.getCause();
        for (Throwable t : List.of(root, e))
            for (StackTraceElement f : t.getStackTrace())
                if (f.getClassName().startsWith("com.capsule.")) return f.getFileName() + ":" + f.getLineNumber();
        return "?";
    }

    private static final java.util.regex.Pattern HTTP_STATUS = java.util.regex.Pattern.compile(" HTTP (\\d{3})");

    /**
     * LLM 공급자 계정 · 상태 문제 (#장애, ADR 0060): 공급자 · 원인마다 처음 한 번, 30분 쉼.
     * 원인을 못 나누는 실패(시간 초과 · 형식 오류 · 거절)는 대체 대사 급증이 잡는다
     */
    public void providerError(String provider, String purpose, String error) {
        String cause = cause(error);
        if (cause == null) return;
        alertOnce(
                OpsProperties.ALERTS,
                "provider:" + provider + ":" + cause,
                COOLDOWN,
                ":x: LLM 공급자 오류 · " + provider + " · " + cause + " · 용도 " + purpose + " (같은 원인은 30분 동안 다시 안 보냄)");
    }

    /** LlmCallException 글("anthropic HTTP 401: …" · "openai 연결 실패: …")에서 원인. 못 나누면 null */
    static String cause(String error) {
        if (error == null) return null;
        var m = HTTP_STATUS.matcher(error);
        if (m.find()) {
            int s = Integer.parseInt(m.group(1));
            // Anthropic은 크레딧 소진을 400 "Your credit balance is too low"로 준다
            if (s == 402 || error.contains("credit balance")) return "잔액 부족 (HTTP " + s + ")";
            if (s == 401 || s == 403) return "키 무효 · 권한 없음 (HTTP " + s + ")";
            if (s == 429) return "요청 한도 초과 (HTTP 429)";
            if (s >= 500) return "공급자 장애 (HTTP " + s + ")";
            return null;
        }
        return error.contains("연결 실패") ? "연결 실패" : null;
    }

    /** 경로의 숫자 · UUID는 {id}로 (같은 종류로 묶고, 사용자 id가 길게 남지 않게) */
    public static String path(String uri) {
        return uri.replaceAll("/[0-9a-fA-F-]{36}(?=/|$)", "/{id}").replaceAll("/\\d+(?=/|$)", "/{id}");
    }

    private void post(String channel, String text) {
        if (props.slack().on(channel)) outbox.add("SLACK", channel, com.capsule.ops.client.SlackClient.payload(text));
    }

    /** 오늘(KST) 셈에 더한다. 어제 요약(OpsDigest)이 읽는다. 3일 뒤 사라짐 */
    public void addToday(String metric, long amount) {
        later(() -> add(metric, amount));
    }

    /** LLM 비용(마이크로 달러) · 실패. 오늘 합이 기준을 넘는 순간 #운영-매일에 하루 한 번 */
    public void addCost(long micros, boolean failed) {
        later(() -> {
            long today = add("llm_cost_micros", micros);
            if (failed) add("llm_failed", 1);
            double limit = props.dailyCostAlertUsd() * 1_000_000;
            if (limit > 0 && today >= limit && today - micros < limit)
                once(
                        OpsProperties.DAILY,
                        "cost:" + LocalDate.now(clock.withZone(ClockConfig.KST)),
                        Duration.ofDays(1),
                        String.format(":money_with_wings: 오늘 LLM 비용이 $%.2f를 넘었습니다", props.dailyCostAlertUsd()));
        });
    }

    private long add(String metric, long amount) {
        String key = dayKey(LocalDate.now(clock.withZone(ClockConfig.KST)), metric);
        Long n = redis.opsForValue().increment(key, amount);
        if (n != null && n == amount) redis.expire(key, Duration.ofDays(3));
        return n == null ? 0 : n;
    }

    public long day(LocalDate day, String metric) {
        String v = redis.opsForValue().get(dayKey(day, metric));
        return v == null ? 0 : Long.parseLong(v);
    }

    static String dayKey(LocalDate day, String metric) {
        return "ops:day:" + day + ":" + metric;
    }

    /** 채널에 알림 한 줄 (봇 토큰 · 채널 이름이 비면 안 보냄) */
    public void alert(String channel, String text) {
        if (!props.slack().on(channel)) return;
        later(() -> outbox.add("SLACK", channel, com.capsule.ops.client.SlackClient.payload(text)));
    }

    /** key마다 cooldown 안에 한 번만 */
    public void alertOnce(String channel, String key, Duration cooldown, String text) {
        if (!props.slack().on(channel)) return;
        later(() -> once(channel, key, cooldown, text));
    }

    private void once(String channel, String key, Duration cooldown, String text) {
        if (!props.slack().on(channel)) return;
        if (Boolean.TRUE.equals(redis.opsForValue().setIfAbsent("ops:cool:" + key, "1", cooldown)))
            outbox.add("SLACK", channel, com.capsule.ops.client.SlackClient.payload(text));
    }
}
