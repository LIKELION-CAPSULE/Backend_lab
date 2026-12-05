package com.capsule.ops;

import static org.assertj.core.api.Assertions.assertThat;

import com.capsule.TestcontainersConfiguration;
import com.capsule.dialogue.api.DialogueEvents.LlmCalled;
import com.capsule.dialogue.api.DialogueEvents.MessageAnswered;
import com.capsule.dialogue.api.DialogueEvents.MessageReported;
import com.capsule.ops.config.OpsProperties;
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
            "capsule.ops.slack.bot-token=xoxb-test", // 채널 이름은 application.yml 기본값
            "capsule.ops.send-interval=PT1H", // 배치가 테스트 도중 집지 않게
            "capsule.ops.async=false" // 셈 · 알림을 그 자리에서 (운영은 커밋 뒤 따로)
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

    @Autowired
    com.capsule.ops.service.OpsSignals signals;

    @Autowired
    org.springframework.transaction.support.TransactionTemplate transactions;

    /** 서버 시작 점검(ProviderCheck)은 따로 돌아 '서버가 떴습니다'를 늦게 쌓는다: 첫 테스트 전에 그것까지 기다렸다 지운다 */
    static boolean started;

    @BeforeEach
    void clean() throws InterruptedException {
        for (int i = 0; i < 100 && !started; i++) {
            started = !slackTexts("alerts").isEmpty();
            if (!started) Thread.sleep(50);
        }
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
    void ratedSignalsAlertOnlyAboveTheirShare() {
        // analytics.md: 대체 대사는 10번 이상이면서 답장의 10%, 5xx는 20번 이상이면서 요청의 2%
        for (int i = 0; i < 200; i++) events.publishEvent(answered(false, 0));
        for (int i = 0; i < 12; i++) events.publishEvent(answered(true, 0)); // 12 / 212 ≈ 6%
        for (int i = 0; i < 2000; i++) signals.total("requests");
        for (int i = 0; i < 25; i++) signals.count("server-error"); // 25 / 2000 ≈ 1%
        assertThat(slackTargets()).isEmpty();

        for (int i = 0; i < 20; i++) signals.count("server-error"); // 45 / 2000 > 2%
        assertThat(slackTargets()).containsExactly("alerts");
    }

    @Test
    void signupsGoToActivityTheBetaCapToAlertsAndFirstChatsAreCounted() {
        // #운영-실시간은 새 가입만. 정원 90%는 #장애에 한 번, 새 가입자의 첫 대화는 어제 요약용 셈에 한 번 (ADR 0060)
        signals.signedUp(41, "KAKAO", () -> 899, 1000);
        signals.signedUp(42, "EMAIL", () -> 900, 1000);
        signals.signedUp(43, "EMAIL", () -> 950, 1000); // 90% 알림은 이미 보냄
        MessageAnswered first = new MessageAnswered(
                41, 70, 4, "BASIC", "TEXT", false, false, false, 0, "v9", 12, 2, 1500, Instant.now());
        events.publishEvent(first);
        events.publishEvent(first); // 둘째 답장부터는 안 옴
        events.publishEvent(answered(false, 0)); // 7일 안에 가입하지 않은 사용자(7)는 안 셈

        assertThat(slackTexts("activity"))
                .containsExactly(
                        ":tada: 새 가입 · 카카오 · 오늘 1번째 · 전체 899 / 1000명 (사용자 41)",
                        ":tada: 새 가입 · 이메일 · 오늘 2번째 · 전체 900 / 1000명 (사용자 42)",
                        ":tada: 새 가입 · 이메일 · 오늘 3번째 · 전체 950 / 1000명 (사용자 43)");
        assertThat(slackTexts("alerts")).containsExactly(":warning: 베타 정원의 90%: 900 / 1000명");
        assertThat(signals.day(java.time.LocalDate.now(java.time.ZoneId.of("Asia/Seoul")), "first_chats"))
                .isEqualTo(1);
    }

    @Test
    void providerFailuresAlertOncePerCause() {
        // 원인을 나눌 수 있는 실패만, 공급자 · 원인마다 한 번 (ADR 0060)
        events.publishEvent(new LlmCalled("CHAT", "m", 0, true, "anthropic", "anthropic HTTP 401: invalid x-api-key"));
        events.publishEvent(new LlmCalled("CHAT", "m", 0, true, "anthropic", "anthropic HTTP 401: invalid x-api-key"));
        events.publishEvent(new LlmCalled(
                "MEMORY", "m", 0, true, "anthropic", "anthropic HTTP 400: Your credit balance is too low"));
        events.publishEvent(new LlmCalled("CHAT", "m", 0, true, "openai", "openai 응답 시간 초과")); // 원인 모름: 급증 알림 몫

        assertThat(slackTexts("alerts"))
                .containsExactly(
                        ":x: LLM 공급자 오류 · anthropic · 키 무효 · 권한 없음 (HTTP 401) · 용도 CHAT (같은 원인은 30분 동안 다시 안 보냄)",
                        ":x: LLM 공급자 오류 · anthropic · 잔액 부족 (HTTP 400) · 용도 MEMORY (같은 원인은 30분 동안 다시 안 보냄)");
    }

    @Test
    void eachKindOfServerErrorAlertsOnceWithoutItsMessage() {
        // 예외 메시지에는 대화 글이 섞일 수 있어 보내지 않는다. 같은 종류(예외 + 코드 위치)는 10분에 한 번
        signals.serverError("500 POST /api/connections/{id}/messages", boom("사용자가 한 말"));
        signals.serverError("500 POST /api/connections/{id}/messages", boom("또"));
        signals.serverError("28 스트림 도중", new IllegalArgumentException("다른 종류"));

        List<String> texts = slackTexts("alerts");
        assertThat(texts).hasSize(2);
        assertThat(texts.get(0))
                .startsWith(
                        ":x: 서버 오류 · 500 POST /api/connections/{id}/messages · IllegalStateException @ OpsTest.java:")
                .doesNotContain("사용자가 한 말");
        assertThat(com.capsule.ops.service.OpsSignals.path(
                        "/api/connections/512/messages/9f1c2b3a-1111-2222-3333-444455556666"))
                .isEqualTo("/api/connections/{id}/messages/{id}");
    }

    static Throwable boom(String message) {
        return new IllegalStateException(message);
    }

    List<String> slackTexts(String channel) {
        return jdbc.queryForList(
                "SELECT payload->>'text' FROM ops_outbox WHERE sink = 'SLACK' AND target = ? ORDER BY id",
                String.class,
                channel);
    }

    List<String> slackTargets() {
        return jdbc.queryForList("SELECT target FROM ops_outbox WHERE sink = 'SLACK' ORDER BY id", String.class);
    }

    /** 이 테스트 설정(Mixpanel 토큰 + 봇 토큰)의 서버가 보낼 수 있는 행 (여기서 쓰는 채널만) */
    static final List<String> ALL = List.of("MIXPANEL", "SLACK:alerts", "SLACK:voices", "SLACK:activity");

    @Test
    void claimLeasesRowsAndRetryWaits() {
        events.publishEvent(answered(false, 0));
        // 토큰 · 채널이 없는 서버(로컬 기본값으로 공용 DB를 같이 볼 때)는 보낼 표를 건드리지 않는다
        OpsProperties off = new OpsProperties(
                new OpsProperties.Mixpanel("", ""), new OpsProperties.Slack("", java.util.Map.of()), 30);
        new OutboxSender(outbox, null, null, off).drain();
        assertThat(outbox.claim(10, List.of("SLACK:alerts"))).isEmpty(); // 보낼 수 없는 행은 집지 않는다
        List<OutboxRepository.Row> first = outbox.claim(10, ALL);
        assertThat(first).hasSize(1);
        assertThat(outbox.claim(10, ALL)).isEmpty(); // 빌려 갔다: 다른 배치가 다시 집지 않는다
        outbox.later(List.of(first.get(0).id()), Duration.ZERO);
        assertThat(outbox.claim(10, ALL))
                .singleElement()
                .extracting(OutboxRepository.Row::attempts)
                .isEqualTo(2);
        outbox.sent(List.of(first.get(0).id()));
        outbox.later(List.of(first.get(0).id()), Duration.ZERO);
        assertThat(outbox.claim(10, ALL)).isEmpty(); // 보낸 행은 다시 안 집는다
    }

    @Test
    void insideABusinessTransactionTheOutboxRowCommitsWithIt() {
        // 업무 트랜잭션 안(답장 저장처럼)에서는 savepoint로 쌓고, 셈 · 알림은 커밋 뒤에
        transactions.executeWithoutResult(s -> {
            for (int i = 0; i < 10; i++) events.publishEvent(answered(true, 0));
            assertThat(jdbc.queryForObject("SELECT count(*) FROM ops_outbox WHERE sink = 'SLACK'", Integer.class))
                    .isZero(); // 아직 커밋 전: 급증 알림 없음
        });
        assertThat(jdbc.queryForObject("SELECT count(*) FROM ops_outbox WHERE sink = 'MIXPANEL'", Integer.class))
                .isEqualTo(10);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM ops_outbox WHERE sink = 'SLACK'", Integer.class))
                .isEqualTo(1);
        // 롤백된 일은 쌓지도 세지도 않는다
        transactions.executeWithoutResult(s -> {
            events.publishEvent(answered(false, 0));
            s.setRollbackOnly();
        });
        assertThat(jdbc.queryForObject("SELECT count(*) FROM ops_outbox WHERE sink = 'MIXPANEL'", Integer.class))
                .isEqualTo(10);
    }

    @Test
    void backoffGrowsToAnHour() {
        assertThat(OutboxSender.backoff(1)).isEqualTo(Duration.ofMinutes(1));
        assertThat(OutboxSender.backoff(3)).isEqualTo(Duration.ofMinutes(4));
        assertThat(OutboxSender.backoff(10)).isEqualTo(Duration.ofMinutes(60));
    }
}
