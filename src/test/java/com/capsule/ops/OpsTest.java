package com.capsule.ops;

import static org.assertj.core.api.Assertions.assertThat;

import com.capsule.TestcontainersConfiguration;
import com.capsule.dialogue.api.DialogueEvents.MessageAnswered;
import com.capsule.dialogue.api.DialogueEvents.MessageReported;
import com.capsule.ops.repository.OutboxRepository;
import com.capsule.ops.service.OutboxSender;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Import;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

/** 운영 신호 (ADR 0056, analytics.md): 이벤트 → 보낼 표, 급증은 한 번만, 빌림 · 재시도 */
@SpringBootTest(
        properties = {
            "capsule.ops.mixpanel.token=test-token",
            "capsule.ops.slack.alerts=http://127.0.0.1:9/alerts",
            "capsule.ops.slack.voices=http://127.0.0.1:9/voices",
            "capsule.ops.send-interval=PT1H" // 배치가 테스트 도중 집지 않게
        })
@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
class OpsTest {

    @Autowired
    ApplicationEventPublisher events;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    OutboxRepository outbox;

    @Autowired
    StringRedisTemplate redis;

    @BeforeEach
    void clean() {
        jdbc.update("DELETE FROM ops_outbox");
        redis.delete(redis.keys("ops:*"));
    }

    MessageAnswered answered(boolean fallback, int charged) {
        return new MessageAnswered(
                7, 70, 4, "BASIC", "TEXT", true, fallback, false, charged, "v9", 12, 2, 1500, Instant.now());
    }

    @Test
    void anAnswerBecomesMixpanelEventsWithoutContent() {
        events.publishEvent(answered(false, 20));

        // jsonb라 칸 순서 · 공백은 DB가 정한다: 칸 값으로 본다
        List<String> rows = jdbc.queryForList("""
                SELECT concat_ws('|', payload->>'event', payload->'properties'->>'distinct_id',
                       payload->'properties'->>'pipeline_version', payload->'properties'->>'source',
                       payload->'properties'->>'reason', payload->'properties'->>'amount',
                       payload->'properties' ? '$insert_id', payload->'properties' ? 'token')
                  FROM ops_outbox WHERE sink = 'MIXPANEL' ORDER BY id""", String.class);
        // 토큰은 보낼 때 붙인다 (마지막 칸 false)
        assertThat(rows).containsExactly("message_answered|7|v9|server|t|f", "credits_spent|7|server|VOICE|20|t|f");
    }

    @Test
    void aSurgeAlertsOnceAndReportsGoToVoices() {
        for (int i = 0; i < 12; i++) events.publishEvent(answered(true, 0)); // 대체 대사 기준 10번
        events.publishEvent(new MessageReported(7, 4, 99, "OFFENSIVE", Instant.now()));

        assertThat(jdbc.queryForList("SELECT target FROM ops_outbox WHERE sink = 'SLACK' ORDER BY id", String.class))
                .containsExactly("alerts", "voices");
    }

    @Test
    void claimLeasesRowsAndRetryWaits() {
        events.publishEvent(answered(false, 0));
        List<OutboxRepository.Row> first = outbox.claim(10);
        assertThat(first).hasSize(1);
        assertThat(outbox.claim(10)).isEmpty(); // 빌려 갔다: 다른 배치가 다시 집지 않는다
        outbox.later(List.of(first.get(0).id()), Duration.ZERO);
        assertThat(outbox.claim(10))
                .singleElement()
                .extracting(OutboxRepository.Row::attempts)
                .isEqualTo(2);
        outbox.sent(List.of(first.get(0).id()));
        outbox.later(List.of(first.get(0).id()), Duration.ZERO);
        assertThat(outbox.claim(10)).isEmpty(); // 보낸 행은 다시 안 집는다
    }

    @Test
    void backoffGrowsToAnHour() {
        assertThat(OutboxSender.backoff(1)).isEqualTo(Duration.ofMinutes(1));
        assertThat(OutboxSender.backoff(3)).isEqualTo(Duration.ofMinutes(4));
        assertThat(OutboxSender.backoff(10)).isEqualTo(Duration.ofMinutes(60));
    }
}
