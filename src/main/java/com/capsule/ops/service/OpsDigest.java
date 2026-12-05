package com.capsule.ops.service;

import com.capsule.common.time.ClockConfig;
import com.capsule.ops.config.OpsProperties;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

/** 어제 요약 → #운영-매일 (오전 9시 KST, ADR 0056). 서버가 여러 대여도 Redis로 한 번만 */
@Service
@RequiredArgsConstructor
public class OpsDigest {

    private static final Logger log = LoggerFactory.getLogger(OpsDigest.class);

    private final OpsSignals signals;
    private final OpsProperties props;
    private final StringRedisTemplate redis;
    private final Clock clock;

    @Scheduled(cron = "0 0 9 * * *", zone = "Asia/Seoul")
    public void yesterday() {
        if (!props.slack().on(OpsProperties.DAILY)) return;
        LocalDate day = LocalDate.now(clock.withZone(ClockConfig.KST)).minusDays(1);
        try {
            if (!Boolean.TRUE.equals(redis.opsForValue().setIfAbsent("ops:digest:" + day, "1", Duration.ofDays(2))))
                return;
            signals.alert(OpsProperties.DAILY, text(day));
        } catch (RuntimeException e) {
            log.warn("어제 요약 실패: {}", e.toString());
        }
    }

    String text(LocalDate day) {
        long messages = signals.day(day, "messages");
        long fallbacks = signals.day(day, "fallbacks");
        return String.format(
                """
                :bar_chart: 캡슐 어제 요약 · %s · %s
                가입 %d (첫 대화 %d) · 연결 %d · 답장 %d (음성 %d, 대체 대사 %d) · 메이트가 먼저 한 말 %d
                연결 시간 %.1f시간 · 신고 %d
                LLM 비용 $%.2f (실패 %d번) · 음성 실패 %d번 · 보이스 환불 %d번 · 하루 상한 도달 %d번""",
                day,
                OpsRecorder.appEnv(),
                signals.day(day, "signups"),
                signals.day(day, "first_chats"),
                signals.day(day, "connections"),
                messages,
                signals.day(day, "voice_messages"),
                fallbacks,
                signals.day(day, "mate_spoke"),
                signals.day(day, "connected_seconds") / 3600.0,
                signals.day(day, "reports"),
                signals.day(day, "llm_cost_micros") / 1_000_000.0,
                signals.day(day, "llm_failed"),
                signals.day(day, "voice_failed"),
                signals.day(day, "voice_refunds"),
                signals.day(day, "chat_limits"));
    }
}
