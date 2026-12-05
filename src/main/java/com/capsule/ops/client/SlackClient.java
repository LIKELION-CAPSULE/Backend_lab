package com.capsule.ops.client;

import java.net.http.HttpClient;
import java.time.Duration;
import java.util.Map;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.json.JsonMapper;

/** Slack 앱 봇 chat.postMessage (ADR 0060). 실패는 예외 (보낼 표가 다시 시도) */
@Component
public class SlackClient {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final RestClient http;

    public SlackClient() {
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(
                HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build());
        factory.setReadTimeout(Duration.ofSeconds(10));
        this.http = RestClient.builder().requestFactory(factory).build();
    }

    /** 보낼 표에 쌓을 모양 */
    public static String payload(String text) {
        return JSON.writeValueAsString(Map.of("text", text));
    }

    /** Slack은 실패도 HTTP 200에 {"ok":false,"error":"not_in_channel"}로 답한다. 그 error를 담는다 (토큰은 안 담김) */
    public static class Rejected extends RuntimeException {
        public Rejected(String error) {
            super("Slack 거절: " + error);
        }
    }

    /** 보낼 표에 쌓인 모양({"text": …})에 채널을 붙여 보낸다 */
    public void post(String botToken, String channel, String payloadJson) {
        Map<String, Object> body = new java.util.LinkedHashMap<>();
        body.put("channel", channel);
        JSON.readTree(payloadJson).properties().forEach(p -> body.put(p.getKey(), p.getValue()));
        String res = http.post()
                .uri("https://slack.com/api/chat.postMessage")
                .headers(h -> h.setBearerAuth(botToken))
                .contentType(MediaType.APPLICATION_JSON)
                .body(JSON.writeValueAsString(body))
                .retrieve()
                .body(String.class);
        tools.jackson.databind.JsonNode answer = JSON.readTree(res == null ? "{}" : res);
        if (!answer.path("ok").asBoolean(false))
            throw new Rejected(answer.path("error").asString("빈 답"));
    }
}
