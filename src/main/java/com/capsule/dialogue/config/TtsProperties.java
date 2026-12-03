package com.capsule.dialogue.config;

import java.util.Map;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.ConstructorBinding;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * 음성 TTS 설정 (ADR 0034, api.md 28 '음성'). application.yml에 두지 않고 기본값을 여기 둔다 (공용 파일을 바꾸지 않게).
 * 운영에서 켜려면 환경 변수 CAPSULE_TTS_PROVIDER=openai (키는 LLM과 같은 OPENAI_API_KEY).
 *
 * ElevenLabs로 켜려면 CAPSULE_TTS_PROVIDER=elevenlabs + ELEVENLABS_API_KEY + CAPSULE_TTS_ELEVENLABS_VOICE (ADR 0045).
 *
 * @param provider fake(기본, 무음 · 비용 없음) · openai · elevenlabs
 * @param model OpenAI 음성 모델. 이름 · 가격은 바꾸기 전에 공식 문서로 확인
 * @param voice 메이트별 목소리가 없을 때 쓰는 목소리
 * @param voices 메이트 id → 목소리 이름
 * @param instructions 말투 지시 (gpt-4o-mini-tts처럼 instructions를 받는 모델만). 비우면 보내지 않음
 * @param firstClauseMin 첫 조각을 쉼표에서도 자를 최소 글자 수 (첫 소리를 빨리 내려고)
 * @param waitAfterDone done을 보낸 뒤 남은 음성을 기다리는 한도. 넘으면 audio_end complete=false
 * @param elevenlabs ElevenLabs 설정 (model · voice · instructions · voices 위 칸은 OpenAI용)
 * @param httpTimeout 조각 하나의 공급자 응답(본문 끝까지) 한도. LLM 한도(30초)와 따로: 한 문장은 보통 1~3초라, 걸린 조각 하나가
 *     waitAfterDone(30초)를 다 먹어 그 턴 음성이 끝나지 않게
 */
@ConfigurationProperties("capsule.tts")
public record TtsProperties(
        @DefaultValue("fake") String provider,
        @DefaultValue("gpt-4o-mini-tts") String model,
        @DefaultValue("coral") String voice,
        Map<Long, String> voices,
        @DefaultValue("") String instructions,
        @DefaultValue("6") int firstClauseMin,
        @DefaultValue("30s") java.time.Duration waitAfterDone,
        @DefaultValue ElevenLabs elevenlabs,
        @DefaultValue("15s") java.time.Duration httpTimeout) {

    @ConstructorBinding
    public TtsProperties {
        voices = voices == null ? Map.of() : Map.copyOf(voices);
        elevenlabs = elevenlabs == null ? ElevenLabs.DEFAULTS : elevenlabs;
        httpTimeout = httpTimeout == null ? java.time.Duration.ofSeconds(15) : httpTimeout;
    }

    public TtsProperties(
            String provider,
            String model,
            String voice,
            Map<Long, String> voices,
            String instructions,
            int firstClauseMin,
            java.time.Duration waitAfterDone) {
        this(provider, model, voice, voices, instructions, firstClauseMin, waitAfterDone, null, null);
    }

    /**
     * ElevenLabs (ADR 0045). 값 · 이름은 바꾸기 전에 공식 문서로 확인
     *
     * @param apiKey 비우면 환경 변수 ELEVENLABS_API_KEY
     * @param model 메이트 목소리에 모델이 없을 때. eleven_v3 · v4 계열만 목소리 태그를 읽는다
     * @param voice 메이트 목소리에 ID가 없을 때의 목소리 ID
     * @param stability 0~1. 낮을수록 감정 폭이 크고 불안정
     * @param similarityBoost 0~1. 원래 목소리에 얼마나 붙을지
     * @param style 0~1. 원래 목소리의 말투를 얼마나 과장할지 (높으면 느려지고 불안정)
     * @param speakerBoost 원래 목소리에 더 붙인다 (조금 느려짐)
     * @param languageCode 언어 고정 (예: ko). 비우면 보내지 않음 (모델이 알아서)
     */
    public record ElevenLabs(
            @DefaultValue("") String apiKey,
            @DefaultValue("https://api.elevenlabs.io") String baseUrl,
            @DefaultValue("eleven_v4_turbo") String model,
            @DefaultValue("") String voice,
            @DefaultValue("0.5") double stability,
            @DefaultValue("0.75") double similarityBoost,
            @DefaultValue("0") double style,
            @DefaultValue("true") boolean speakerBoost,
            @DefaultValue("") String languageCode) {

        public static final ElevenLabs DEFAULTS =
                new ElevenLabs("", "https://api.elevenlabs.io", "eleven_v4_turbo", "", 0.5, 0.75, 0, true, "");
    }

    // TODO(judgment): J-10 메이트별 실제 목소리. 이제 메이트 데이터(characters.tts_voice, ADR 0036)가 먼저고, 이 값은 비었을 때만
    public String voiceFor(long mateId) {
        return provider.equals("elevenlabs") ? elevenlabs.voice() : voices.getOrDefault(mateId, voice);
    }
}
