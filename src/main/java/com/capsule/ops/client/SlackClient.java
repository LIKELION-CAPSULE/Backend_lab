package com.capsule.ops.client;

import java.net.http.HttpClient;
import java.time.Duration;
import java.util.Map;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.json.JsonMapper;

/** Slack Incoming Webhook (ADR 0056). 채널마다 주소가 따로라 주소를 받아 보낸다. 실패는 예외 (보낼 표가 다시 시도) */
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

    public void post(String webhook, String payloadJson) {
        http.post()
                .uri(webhook)
                .contentType(MediaType.APPLICATION_JSON)
                .body(payloadJson)
                .retrieve()
                .toBodilessEntity();
    }
}
