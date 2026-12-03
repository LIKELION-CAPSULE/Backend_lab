package com.capsule.dialogue.config;

import com.capsule.dialogue.client.ElevenLabsTtsClient;
import com.capsule.dialogue.client.FakeTtsClient;
import com.capsule.dialogue.client.OpenAiTtsClient;
import com.capsule.dialogue.client.RoutingTtsClient;
import com.capsule.dialogue.client.TtsClient;
import java.util.LinkedHashMap;
import java.util.Map;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;

/**
 * 음성 공급자 (ADR 0034 · 0045 · 0046). 키가 있는 공급자를 전부 만들어 두고, 메이트 목소리 모델로 고른다(RoutingTtsClient).
 * 기본 공급자(capsule.tts.provider)는 모델이 빈 메이트가 쓴다. 기본은 가짜라 비용이 들지 않는다. 공급자가 달라도 API · 프론트는 그대로 (mp3)
 */
@Slf4j
@Configuration
public class TtsConfig {

    @Bean
    public TtsClient ttsClient(TtsProperties tts, LlmProperties llm, Environment env) {
        Map<String, TtsClient> clients = new LinkedHashMap<>();
        clients.put("fake", new FakeTtsClient());
        if (llm.openai().hasKey()) clients.put("openai", new OpenAiTtsClient(llm, tts));
        String key = elevenLabsKey(tts, env);
        if (!key.isBlank())
            clients.put("elevenlabs", new ElevenLabsTtsClient(llm, tts.elevenlabs(), key, tts.httpTimeout()));
        // 기본 공급자를 켰는데 키가 없으면 모든 메이트가 매 턴 실패하므로 시작에서 막는다 (LLM 공급자와 같은 방식)
        switch (tts.provider()) {
            case "fake" -> {}
            case "openai" -> {
                if (!clients.containsKey("openai"))
                    throw new IllegalStateException("capsule.tts.provider=openai인데 OPENAI_API_KEY가 없음");
            }
            case "elevenlabs" -> {
                if (!clients.containsKey("elevenlabs"))
                    throw new IllegalStateException("capsule.tts.provider=elevenlabs인데 ELEVENLABS_API_KEY가 없음");
                // 목소리를 안 정한 메이트는 이 목소리로 말한다: 없으면 그 메이트는 매 턴 실패
                if (tts.elevenlabs().voice().isBlank())
                    throw new IllegalStateException(
                            "capsule.tts.provider=elevenlabs인데 CAPSULE_TTS_ELEVENLABS_VOICE(기본 목소리 ID)가 없음");
            }
            default -> throw new IllegalStateException("모르는 capsule.tts.provider: " + tts.provider());
        }
        log.info("음성 공급자: 기본 {}, 메이트가 고를 수 있는 것 {}", tts.provider(), clients.keySet());
        return new RoutingTtsClient(tts.provider(), clients);
    }

    /** ElevenLabs 키: capsule.tts.elevenlabs.api-key, 비면 ELEVENLABS_API_KEY. 없으면 빈 값 (실험실도 같은 키) */
    public static String elevenLabsKey(TtsProperties tts, Environment env) {
        String key = tts.elevenlabs().apiKey();
        return key.isBlank() ? env.getProperty("ELEVENLABS_API_KEY", "") : key;
    }
}
