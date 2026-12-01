package com.capsule.ops.config;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * 운영 신호 설정 (ADR 0056, application.yml capsule.ops). 값이 비면 그쪽은 꺼진다.
 *
 * @param dailyCostAlertUsd 오늘 LLM 비용이 이 값을 넘으면 #운영-매일에 한 번
 * @param sendInterval 보낼 표를 비우는 간격
 */
@ConfigurationProperties("capsule.ops")
public record OpsProperties(
        @DefaultValue Mixpanel mixpanel,
        @DefaultValue Slack slack,
        @DefaultValue("30") double dailyCostAlertUsd,
        @DefaultValue("PT5S") Duration sendInterval) {

    public record Mixpanel(
            @DefaultValue("") String token,
            @DefaultValue("https://api.mixpanel.com") String host) {

        public boolean on() {
            return token != null && !token.isBlank();
        }
    }

    /** 채널 키 → Incoming Webhook 주소 */
    public record Slack(
            @DefaultValue("") String alerts,
            @DefaultValue("") String safety,
            @DefaultValue("") String voices,
            @DefaultValue("") String daily,
            @DefaultValue("") String activity) {

        /** 채널 키의 웹훅. 없으면 빈 값 */
        public String webhook(String channel) {
            String url = switch (channel) {
                case ALERTS -> alerts;
                case SAFETY -> safety;
                case VOICES -> voices;
                case DAILY -> daily;
                case ACTIVITY -> activity;
                default -> "";
            };
            return url == null ? "" : url;
        }

        public boolean on(String channel) {
            return !webhook(channel).isBlank();
        }
    }

    public static final String ALERTS = "alerts";
    public static final String SAFETY = "safety";
    public static final String VOICES = "voices";
    public static final String DAILY = "daily";
    /** #운영-실시간: 새 가입 · 첫 대화 · 베타 정원 */
    public static final String ACTIVITY = "activity";
}
