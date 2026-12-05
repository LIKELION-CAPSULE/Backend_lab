package com.capsule.ops.config;

import java.util.List;
import java.util.Map;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * 운영 신호 설정 (ADR 0056, application.yml capsule.ops). 값이 비면 그쪽은 꺼진다.
 *
 * @param dailyCostAlertUsd 오늘 LLM 비용이 이 값을 넘으면 #운영-매일에 한 번.
 *     보낼 표를 비우는 간격(capsule.ops.send-interval)은 OutboxSender의 @Scheduled가 바로 읽는다
 */
@ConfigurationProperties("capsule.ops")
public record OpsProperties(
        @DefaultValue Mixpanel mixpanel,
        @DefaultValue Slack slack,
        @DefaultValue("30") double dailyCostAlertUsd) {

    public record Mixpanel(
            @DefaultValue("") String token,
            @DefaultValue("https://api.mixpanel.com") String host) {

        public boolean on() {
            return token != null && !token.isBlank();
        }
    }

    /** Slack 앱 봇 토큰 하나 + 채널 키 → 채널 이름 (ADR 0060) */
    public record Slack(@DefaultValue("") String botToken, Map<String, String> channels) {

        /** 채널 키의 채널 이름. 없으면 빈 값 */
        public String channel(String key) {
            String name = channels == null ? null : channels.get(key);
            return name == null ? "" : name;
        }

        public boolean on(String key) {
            return botToken != null && !botToken.isBlank() && !channel(key).isBlank();
        }
    }

    public static final String ALERTS = "alerts";
    public static final String SAFETY = "safety";
    public static final String VOICES = "voices";
    public static final String DAILY = "daily";
    /** #운영-실시간: 새 가입 */
    public static final String ACTIVITY = "activity";

    public static final List<String> CHANNELS = List.of(ALERTS, SAFETY, VOICES, DAILY, ACTIVITY);
}
