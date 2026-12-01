package com.capsule.dialogue.client;

import com.capsule.dialogue.config.LlmProperties;
import com.capsule.dialogue.config.TtsProperties;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Consumer;
import org.springframework.http.MediaType;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

/**
 * ElevenLabs 음성 (POST /v1/text-to-speech/{voice}/stream, ADR 0045). 받는 대로 넘긴다 (OpenAI와 같은 방식).
 * 목소리 태그(Speech.tags, "[whispers]")는 태그를 읽는 모델(eleven_v3 · v4 계열)에만 글 앞에 붙인다. 유료: 운영 설정으로 켰을 때만
 */
public class ElevenLabsTtsClient implements TtsClient {

    static final String MODEL_PREFIX = "eleven_";

    private final RestClient http;
    private final TtsProperties.ElevenLabs props;

    public ElevenLabsTtsClient(LlmProperties llm, TtsProperties.ElevenLabs props, String apiKey) {
        this(llm, props, apiKey, llm.httpTimeout());
    }

    /** @param timeout 조각 하나의 응답 한도 (TtsProperties.httpTimeout) */
    public ElevenLabsTtsClient(LlmProperties llm, TtsProperties.ElevenLabs props, String apiKey, Duration timeout) {
        this.props = props;
        this.http = LlmHttp.client(props.baseUrl(), llm.connectTimeout(), timeout, h -> h.set("xi-api-key", apiKey));
    }

    @Override
    public String name() {
        return "elevenlabs";
    }

    @Override
    public boolean accepts(String model) {
        return model != null && model.startsWith(MODEL_PREFIX);
    }

    /** 태그를 읽는 모델. 다른 모델(flash · multilingual v2)은 "[whispers]"를 소리 내어 읽는다 */
    public static boolean readsTags(String model) {
        return model.startsWith("eleven_v3") || model.startsWith("eleven_v4");
    }

    @Override
    public void speak(Speech speech, Consumer<byte[]> onChunk) {
        String model = speech.model() == null || speech.model().isBlank() ? props.model() : speech.model();
        String voice = speech.voice() == null || speech.voice().isBlank() ? props.voice() : speech.voice();
        // 기본 공급자가 아닐 때는 기본 목소리 없이 뜬다: 메이트 행에 목소리 ID가 없으면 이유를 남기고 실패 (글 대화는 그대로)
        if (voice.isBlank())
            throw LlmCallException.invalid(name(), "목소리 ID 없음 (메이트 tts_voice · CAPSULE_TTS_ELEVENLABS_VOICE)");
        String text = speech.tags() != null && !speech.tags().isBlank() && readsTags(model)
                ? speech.tags().strip() + " " + speech.text()
                : speech.text();
        Map<String, Object> settings = new LinkedHashMap<>();
        settings.put("stability", props.stability());
        settings.put("similarity_boost", props.similarityBoost());
        settings.put("style", props.style());
        settings.put("use_speaker_boost", props.speakerBoost());
        settings.put("speed", speech.speed()); // 0.7~1.2 (말 빠르기 29는 0.85 · 1 · 1.2)
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("text", text);
        body.put("model_id", model);
        if (!props.languageCode().isBlank()) body.put("language_code", props.languageCode());
        body.put("voice_settings", settings);
        try {
            http.post()
                    .uri(u -> u.path("/v1/text-to-speech/{voice}/stream")
                            .queryParam("output_format", "mp3_44100_128")
                            .build(voice))
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(LlmJson.write(body))
                    .exchange((request, response) -> {
                        int status = response.getStatusCode().value();
                        try (InputStream in = response.getBody()) {
                            if (status >= 400) {
                                throw LlmCallException.http(
                                        name(), status, new String(in.readAllBytes(), StandardCharsets.UTF_8));
                            }
                            OpenAiTtsClient.relay(in, onChunk);
                        }
                        return null;
                    });
        } catch (LlmCallException e) {
            throw e;
        } catch (RestClientException e) {
            throw LlmHttp.isTimeout(e) ? LlmCallException.timeout(name(), e) : LlmCallException.io(name(), e);
        }
    }
}
