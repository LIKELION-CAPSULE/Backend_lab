package com.capsule.dialogue.client;

import java.util.function.Consumer;

/** 글 → 음성 (ADR 0034 · 0045). 공급자마다 구현 하나: 가짜(기본) · OpenAI · ElevenLabs. 운영 설정 capsule.tts.provider로 갈아 끼운다 */
public interface TtsClient {

    String FORMAT = "mp3";

    String name();

    /**
     * 메이트 목소리(characters.tts_model)가 이 공급자 것인지. 아니면(공급자를 바꾼 직후) 메이트 칸을 무시하고 기본 목소리로 말한다:
     * OpenAI 목소리 이름을 ElevenLabs에 보내면 매 턴 실패한다
     */
    default boolean accepts(String model) {
        return true;
    }

    /**
     * 글 하나를 음성(mp3)으로 바꿔 받는 대로 onChunk에 넘긴다 (다 받을 때까지 막힘). 실패하면 예외
     *
     * @param speed 0.25~4.0, 1이 보통
     */
    void speak(Speech speech, Consumer<byte[]> onChunk);

    /**
     * @param voice 목소리 (OpenAI 이름 · ElevenLabs ID). null이면 공급자 기본값
     * @param model 메이트 목소리의 모델 (ADR 0036). null이면 공급자 기본값
     * @param tags 목소리 태그 (ADR 0045, 예: "[whispers]"). 태그를 읽는 모델만 글 앞에 붙인다. 없으면 null
     */
    record Speech(String text, String voice, double speed, String instructions, String model, String tags) {

        public Speech(String text, String voice, double speed, String instructions, String model) {
            this(text, voice, speed, instructions, model, null);
        }

        public Speech(String text, String voice, double speed, String instructions) {
            this(text, voice, speed, instructions, null, null);
        }
    }
}
