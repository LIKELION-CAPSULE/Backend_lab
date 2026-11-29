package com.capsule.dialogue.client;

import static org.assertj.core.api.Assertions.assertThat;

import com.capsule.dialogue.dto.LlmContext;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

/** Langfuse로 보내는 OTLP/JSON 모양과 보내는 범위 (ADR 0038) */
class LangfuseExporterTest {

    @Test
    void buildsOneOtlpSpanPerCall() {
        UUID trace = UUID.fromString("5b8efff7-9803-8103-d269-b633813fc60c");
        Map<String, Object> a = new LinkedHashMap<>();
        a.put("langfuse.observation.type", "generation");
        a.put("langfuse.observation.output", null); // 값이 없으면 속성째 뺀다
        a.put("count", 3);
        JsonNode span = LlmJson.JSON
                .readTree(
                        LangfuseExporter.spans(trace, "CHAT", Instant.ofEpochSecond(1, 5), Instant.ofEpochSecond(2), a))
                .at("/resourceSpans/0/scopeSpans/0/spans/0");
        assertThat(span.path("traceId").asText()).isEqualTo("5b8efff798038103d269b633813fc60c");
        assertThat(span.path("spanId").asText()).hasSize(16);
        assertThat(span.path("startTimeUnixNano").asText()).isEqualTo("1000000005");
        assertThat(span.path("attributes")).hasSize(2);
        assertThat(span.at("/attributes/0/value/stringValue").asText()).isEqualTo("generation");
        assertThat(span.at("/attributes/1/value/intValue").asText()).isEqualTo("3");
    }

    @Test
    void sendsOnlyWithKeysAndKeepsRealUsersOutByDefault() {
        assertThat(new LangfuseExporter("h", "", "", false, "t").enabled(LlmContext.EVAL))
                .isFalse();
        LangfuseExporter on = new LangfuseExporter("h", "pk", "sk", false, "t");
        assertThat(on.enabled(LlmContext.EVAL)).isTrue();
        assertThat(on.enabled(LlmContext.LAB)).isTrue();
        assertThat(on.enabled(LlmContext.APP)).isFalse();
        assertThat(new LangfuseExporter("h", "pk", "sk", true, "t").enabled(LlmContext.APP))
                .isTrue();
    }
}
