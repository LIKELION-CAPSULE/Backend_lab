package com.capsule.ops.service;

import com.capsule.credit.api.AttendanceGrantedEvent;
import com.capsule.dialogue.api.DialogueEvents.LlmCalled;
import com.capsule.dialogue.api.DialogueEvents.MateSpoke;
import com.capsule.dialogue.api.DialogueEvents.MemorySkipped;
import com.capsule.dialogue.api.DialogueEvents.MessageAnswered;
import com.capsule.dialogue.api.DialogueEvents.MessageDeleted;
import com.capsule.dialogue.api.DialogueEvents.MessageReported;
import com.capsule.dialogue.api.DialogueEvents.SafetyFlagged;
import com.capsule.dialogue.api.DialogueEvents.VoiceFailed;
import com.capsule.ops.client.MixpanelClient;
import com.capsule.ops.config.OpsProperties;
import com.capsule.ops.repository.OutboxRepository;
import com.capsule.session.api.ConnectionEndedEvent;
import com.capsule.session.api.ConnectionStartedEvent;
import com.capsule.user.api.UserSignedUpEvent;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;

/**
 * 다른 모듈의 이벤트 → Mixpanel 이벤트 · 하루 셈 · Slack 알림 (ADR 0056, analytics.md). 이벤트 이름 · 속성은 analytics.md가 원본.
 * 이벤트를 낸 트랜잭션 안에서 돈다: 보낼 표 행은 업무와 같이 커밋 · 롤백된다. 실패는 로그만 (업무를 막지 않는다)
 */
@Service
@RequiredArgsConstructor
public class OpsRecorder {

    private static final Logger log = LoggerFactory.getLogger(OpsRecorder.class);

    private final OutboxRepository outbox;
    private final OpsSignals signals;
    private final OpsProperties props;
    private final com.capsule.user.api.UserQuery users;

    /** 베타 정원 (명세 4 · 6, user 모듈과 같은 설정) */
    @org.springframework.beans.factory.annotation.Value("${capsule.beta.max-users:100}")
    long betaMaxUsers;

    @EventListener
    public void on(UserSignedUpEvent e) {
        track("signup_completed", e.userId(), e.at(), Map.of("method", e.method()));
        signals.signedUp(e.userId(), e.method(), users::activeUserCount, betaMaxUsers);
    }

    @EventListener
    public void on(ConnectionStartedEvent e) {
        Map<String, Object> p = new LinkedHashMap<>();
        p.put("mate_id", e.mateId());
        p.put("mate_name", e.mateName());
        p.put("episode", e.episode());
        p.put("stage", e.stage());
        p.put("first_meet", e.firstMeet());
        track("connection_started", e.userId(), e.at(), p);
        signals.addToday("connections", 1);
    }

    @EventListener
    public void on(MessageAnswered e) {
        Map<String, Object> p = new LinkedHashMap<>();
        p.put("mate_id", e.mateId());
        p.put("connection_id", e.connectionId());
        p.put("mode", e.mode());
        p.put("input_type", e.inputType());
        p.put("voice", e.voice());
        p.put("fallback", e.fallback());
        p.put("safety_warning", e.safetyWarning());
        p.put("pipeline_version", e.pipelineVersion());
        p.put("reply_chars", e.replyChars());
        p.put("line_count", e.lineCount());
        p.put("latency_ms", e.latencyMs());
        track("message_answered", e.userId(), e.at(), p);
        if (e.charged() > 0) {
            String reason =
                    e.voice() && "ADVANCED".equals(e.mode()) ? "VOICE_ADVANCED" : e.voice() ? "VOICE" : "ADVANCED";
            track("credits_spent", e.userId(), e.at(), Map.of("amount", e.charged(), "reason", reason));
        }
        signals.addToday("messages", 1);
        signals.total("messages"); // 대체 대사 비율의 분모
        signals.answered(e.userId()); // 새 가입자의 첫 대화면 오늘 셈에
        if (e.voice()) signals.addToday("voice_messages", 1);
        if (e.fallback()) {
            signals.addToday("fallbacks", 1);
            signals.count("fallback");
        }
    }

    @EventListener
    public void on(MateSpoke e) {
        Map<String, Object> p = new LinkedHashMap<>();
        p.put("mate_id", e.mateId());
        p.put("connection_id", e.connectionId());
        p.put("trigger", e.trigger());
        p.put("intensity", e.intensity());
        p.put("llm", e.llm());
        p.put("pipeline_version", e.pipelineVersion());
        track("mate_spoke", e.userId(), e.at(), p);
        signals.addToday("mate_spoke", 1);
    }

    @EventListener
    public void on(ConnectionEndedEvent e) {
        Map<String, Object> p = new LinkedHashMap<>();
        p.put("mate_id", e.mateId());
        p.put("connection_id", e.connectionId());
        p.put("end_type", e.endType());
        p.put("connected_seconds", e.connectedSeconds());
        p.put("present_seconds", e.presentSeconds());
        p.put("away_seconds", e.awaySeconds());
        p.put("message_count", e.messageCount());
        p.put("return_count", e.returnCount());
        p.put("tap_count", e.tapCount());
        p.put("stage_before", e.stageBefore());
        p.put("stage_after", e.stageAfter());
        p.put("stage_up", e.stageAfter() > e.stageBefore());
        track("connection_ended", e.userId(), e.at(), p);
        signals.addToday("connected_seconds", e.connectedSeconds());
    }

    @EventListener
    public void on(AttendanceGrantedEvent e) {
        track("credits_granted", e.userId(), Instant.now(), Map.of("kind", "ATTENDANCE", "amount", e.amount()));
    }

    @EventListener
    public void on(MessageReported e) {
        track("message_reported", e.userId(), e.at(), Map.of("mate_id", e.mateId(), "category", e.category()));
        signals.addToday("reports", 1);
        signals.alert(
                OpsProperties.VOICES,
                ":triangular_flag_on_post: 답장 신고 · " + e.category() + " · 메이트 " + e.mateId() + " · 메시지 "
                        + e.messageId());
    }

    @EventListener
    public void on(MessageDeleted e) {
        track("message_deleted", e.userId(), e.at(), Map.of("mate_id", e.mateId()));
    }

    @EventListener
    public void on(SafetyFlagged e) {
        signals.alertOnce(
                OpsProperties.SAFETY,
                "safety:" + e.connectionId(),
                Duration.ofMinutes(10),
                ":warning: 안전 위반 턴 · " + e.category() + " · 연결 " + e.connectionId() + " · 사용자 " + e.userId());
    }

    @EventListener
    public void on(LlmCalled e) {
        signals.addCost(Math.round(e.costUsd() * 1_000_000), e.failed());
        if (e.failed() && e.provider() != null) signals.providerError(e.provider(), e.purpose(), e.error());
    }

    @EventListener
    public void on(com.capsule.dialogue.api.DialogueEvents.ReplyFailed e) {
        signals.count("server-error"); // 스트림 도중 · 환불 실패는 200 뒤라 ServerErrorFilter가 못 센다
        signals.serverError("28 " + ("refund".equals(e.where()) ? "보이스 환불" : "스트림 도중"), e.error());
    }

    @EventListener
    public void on(VoiceFailed e) {
        signals.addToday("voice_failed", 1);
        signals.count("voice-failed");
    }

    @EventListener
    public void on(MemorySkipped e) {
        signals.count("memory-skipped");
    }

    @EventListener
    public void on(com.capsule.dialogue.api.DialogueEvents.VoiceRefunded e) {
        track("credits_granted", e.userId(), e.at(), Map.of("kind", "REFUND", "amount", e.amount()));
        signals.addToday("voice_refunds", 1);
    }

    @EventListener
    public void on(com.capsule.dialogue.api.DialogueEvents.ChatLimitReached e) {
        track("chat_limit_reached", e.userId(), e.at(), Map.of("limit", e.limit()));
        signals.addToday("chat_limits", 1);
    }

    /** 배포 알림: 서버가 뜬 뒤 공급자 점검(dialogue)이 끝나면 커밋 · 환경 + 점검 결과 (ADR 0060) */
    @EventListener
    public void on(com.capsule.dialogue.api.DialogueEvents.ProvidersChecked e) {
        signals.alert(
                OpsProperties.ALERTS,
                ":rocket: 서버가 떴습니다 · " + appEnv() + " · " + appVersion() + "\n" + String.join("\n", e.lines()));
    }

    /** Mixpanel 한 줄 (토큰이 비면 쌓지 않음) */
    private void track(String event, long userId, Instant at, Map<String, Object> extra) {
        if (!props.mixpanel().on()) return;
        try {
            Map<String, Object> p = new LinkedHashMap<>();
            p.put("distinct_id", String.valueOf(userId));
            p.put("time", (at == null ? Instant.now() : at).getEpochSecond());
            p.put("$insert_id", UUID.randomUUID().toString().replace("-", ""));
            p.put("source", "server");
            p.put("app_env", appEnv());
            p.put("app_version", appVersion());
            extra.forEach((k, v) -> {
                if (v != null) p.put(k, v);
            });
            outbox.add("MIXPANEL", null, MixpanelClient.payload(event, p));
        } catch (RuntimeException ex) {
            log.warn("Mixpanel 이벤트 쌓기 실패 ({}): {}", event, ex.toString());
        }
    }

    static String appEnv() {
        String env = System.getenv("RAILWAY_ENVIRONMENT_NAME");
        return env == null || env.isBlank() ? "local" : env;
    }

    static String appVersion() {
        String sha = System.getenv("RAILWAY_GIT_COMMIT_SHA");
        return sha == null || sha.length() < 7 ? "dev" : sha.substring(0, 7);
    }
}
