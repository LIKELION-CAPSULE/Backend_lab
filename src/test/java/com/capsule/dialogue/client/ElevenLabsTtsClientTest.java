package com.capsule.dialogue.client;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.capsule.dialogue.client.TtsClient.Speech;
import com.capsule.dialogue.config.LlmProperties;
import com.capsule.dialogue.config.TtsProperties;
import com.sun.net.httpserver.HttpServer;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

/** ElevenLabs 음성 요청 모양 · 태그 붙이기 (ADR 0045). 실제 키 없이 로컬 서버로 */
class ElevenLabsTtsClientTest {

    HttpServer server;
    String requestUri;
    String key;
    JsonNode requestBody;
    int status = 200;
    byte[] responseBody = new byte[20_000];

    @BeforeEach
    void start() throws IOException {
        for (int i = 0; i < responseBody.length; i++) responseBody[i] = (byte) i;
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            requestUri = exchange.getRequestURI().toString();
            key = exchange.getRequestHeaders().getFirst("xi-api-key");
            requestBody = LlmJson.tree(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            exchange.sendResponseHeaders(status, responseBody.length);
            try (OutputStream os = exchange.getResponseBody()) {
                os.write(responseBody);
            }
        });
        server.start();
    }

    @AfterEach
    void stop() {
        server.stop(0);
    }

    ElevenLabsTtsClient client(String model) {
        String base = "http://127.0.0.1:" + server.getAddress().getPort();
        LlmProperties.Provider none = new LlmProperties.Provider(base, "", null, Map.of(), null, null, null);
        LlmProperties llm = new LlmProperties(
                "fake",
                null,
                Duration.ofSeconds(5),
                Duration.ofSeconds(5),
                0,
                Duration.ofMillis(300),
                false,
                none,
                none,
                none,
                Map.of(),
                Map.of(),
                new LlmProperties.Lab(false, "", 1));
        return new ElevenLabsTtsClient(
                llm,
                new TtsProperties.ElevenLabs("", base, model, "defaultVoice01", 0.5, 0.75, 0, true, ""),
                "test-key",
                llm.httpTimeout());
    }

    @Test
    void postsToTheVoiceStreamWithTagsForTagModels() {
        ByteArrayOutputStream all = new ByteArrayOutputStream();
        client("eleven_v4_turbo")
                .speak(new Speech("알지.", "AbC123xyz", 1.2, "무시됨", null, "[whispers]"), all::writeBytes);

        assertThat(requestUri).isEqualTo("/v1/text-to-speech/AbC123xyz/stream?output_format=mp3_44100_128");
        assertThat(key).isEqualTo("test-key");
        assertThat(requestBody.get("text").asString()).isEqualTo("[whispers] 알지.");
        assertThat(requestBody.get("model_id").asString()).isEqualTo("eleven_v4_turbo");
        assertThat(requestBody.get("voice_settings").get("speed").asDouble()).isEqualTo(1.2);
        assertThat(requestBody.has("instructions")).isFalse();
        assertThat(all.toByteArray()).isEqualTo(responseBody);
    }

    @Test
    void modelsThatDoNotReadTagsGetPlainTextAndBlankVoiceIsTheDefault() {
        // flash 계열은 "[whispers]"를 소리 내어 읽는다
        client("eleven_flash_v2_5").speak(new Speech("알지.", null, 1, null, null, "[whispers]"), b -> {});
        assertThat(requestBody.get("text").asString()).isEqualTo("알지.");
        assertThat(requestUri).startsWith("/v1/text-to-speech/defaultVoice01/stream");
    }

    @Test
    void acceptsOnlyItsOwnModels() {
        ElevenLabsTtsClient c = client("eleven_v4_turbo");
        assertThat(c.accepts("eleven_v3")).isTrue();
        assertThat(c.accepts("gpt-4o-mini-tts")).isFalse();
        assertThat(c.accepts(null)).isFalse();
        assertThat(new FakeTtsClient().accepts("eleven_v3")).isTrue();
    }

    @Test
    void httpErrorIsAnLlmCallException() {
        status = 401;
        responseBody = "{\"detail\":\"bad key\"}".getBytes(StandardCharsets.UTF_8);
        assertThatThrownBy(() -> client("eleven_v4_turbo").speak(new Speech("알지.", "v", 1, null), b -> {}))
                .isInstanceOf(LlmCallException.class);
    }
}
