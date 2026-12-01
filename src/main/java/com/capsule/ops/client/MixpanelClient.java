package com.capsule.ops.client;

import com.capsule.ops.config.OpsProperties;
import java.net.http.HttpClient;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * Mixpanel Ingestion API /track (ADR 0056: SDK 없이 HTTP). 한 번에 50개까지, 프로젝트 토큰은 보낼 때 붙인다(DB에 남기지 않음).
 * strict=1이라 형식이 틀린 이벤트가 있으면 400과 이유를 준다. 실패는 예외 (보낼 표가 다시 시도)
 */
@Component
public class MixpanelClient {

    /** /track 한 번의 최대 이벤트 수 */
    public static final int BATCH = 50;

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final RestClient http;
    private final OpsProperties props;

    public MixpanelClient(OpsProperties props) {
        this.props = props;
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(
                HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build());
        factory.setReadTimeout(Duration.ofSeconds(15));
        this.http = RestClient.builder().requestFactory(factory).build();
    }

    /** 보낼 표에 쌓을 모양 {event, properties} (토큰 없이) */
    public static String payload(String event, Map<String, Object> properties) {
        return JSON.writeValueAsString(Map.of("event", event, "properties", properties));
    }

    /** 쌓아 둔 모양들에 토큰을 붙여 한 번에 */
    public void track(List<String> payloads) {
        List<JsonNode> events = payloads.stream()
                .map(p -> {
                    ObjectNode e = (ObjectNode) JSON.readTree(p);
                    ((ObjectNode) e.get("properties"))
                            .put("token", props.mixpanel().token());
                    return (JsonNode) e;
                })
                .toList();
        http.post()
                .uri(props.mixpanel().host() + "/track?strict=1&ip=0") // ip=0: 서버(Railway) 위치로 찍히지 않게
                .contentType(MediaType.APPLICATION_JSON)
                .accept(MediaType.APPLICATION_JSON)
                .body(JSON.writeValueAsString(events))
                .retrieve()
                .toBodilessEntity();
    }
}
