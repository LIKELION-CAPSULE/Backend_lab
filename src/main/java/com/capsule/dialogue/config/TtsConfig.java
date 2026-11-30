package com.capsule.dialogue.config;

import com.capsule.dialogue.client.ElevenLabsTtsClient;
import com.capsule.dialogue.client.FakeTtsClient;
import com.capsule.dialogue.client.OpenAiTtsClient;
import com.capsule.dialogue.client.TtsClient;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;

/** 음성 공급자 고르기 (ADR 0034 · 0045). 기본은 가짜라 비용이 들지 않는다. 공급자를 바꿔도 API · 프론트는 그대로 (mp3) */
@Configuration
public class TtsConfig {

    @Bean
    public TtsClient ttsClient(TtsProperties tts, LlmProperties llm, Environment env) {
        return switch (tts.provider()) {
            case "fake" -> new FakeTtsClient();
            case "openai" -> {
                // 켰는데 키가 없으면 매 턴 실패하므로 시작에서 막는다 (LLM 공급자와 같은 방식)
                if (!llm.openai().hasKey()) {
                    throw new IllegalStateException("capsule.tts.provider=openai인데 OPENAI_API_KEY가 없음");
                }
                yield new OpenAiTtsClient(llm, tts);
            }
            case "elevenlabs" -> {
                TtsProperties.ElevenLabs e = tts.elevenlabs();
                String key = elevenLabsKey(tts, env);
                if (key.isBlank())
                    throw new IllegalStateException("capsule.tts.provider=elevenlabs인데 ELEVENLABS_API_KEY가 없음");
                // 메이트 목소리가 비었거나 다른 공급자 것이면 이 목소리로 말한다: 없으면 그 메이트는 매 턴 실패
                if (e.voice().isBlank())
                    throw new IllegalStateException(
                            "capsule.tts.provider=elevenlabs인데 CAPSULE_TTS_ELEVENLABS_VOICE(기본 목소리 ID)가 없음");
                yield new ElevenLabsTtsClient(llm, e, key);
            }
            default -> throw new IllegalStateException("모르는 capsule.tts.provider: " + tts.provider());
        };
    }

    /** ElevenLabs 키: capsule.tts.elevenlabs.api-key, 비면 ELEVENLABS_API_KEY. 없으면 빈 값 (실험실도 같은 키) */
    public static String elevenLabsKey(TtsProperties tts, Environment env) {
        String key = tts.elevenlabs().apiKey();
        return key.isBlank() ? env.getProperty("ELEVENLABS_API_KEY", "") : key;
    }
}
