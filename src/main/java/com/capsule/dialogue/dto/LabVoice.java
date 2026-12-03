package com.capsule.dialogue.dto;

import java.util.List;

/** 실험실 음성 테스트 (ADR 0045). 공급자 · 모델 · 목소리 · 태그 · 음성 설정을 한 번씩 바꿔 들어 본다. 서비스 값은 바뀌지 않는다 */
public final class LabVoice {

    private LabVoice() {}

    /**
     * 한 번 읽기. 빈 칸은 지금 운영 설정 값
     *
     * @param provider fake · openai · elevenlabs. 비우면 지금 서비스 공급자
     * @param raw 메이트 답 원문(표정 · 목소리 · 지문 · 말). 있으면 말 · 목소리 줄을 여기서 꺼낸다
     * @param text 읽을 글 (raw가 없을 때)
     * @param voiceLine '목소리:' 줄 이름 (예: "속삭임, 피식"). characterId 메이트의 태그 표로 바꾼다
     * @param tags 태그를 그대로 (예: "[whispers]"). 있으면 voiceLine보다 먼저
     * @param clean 읽기용 정리(지문 · 이모지 · ㅋㅋ 빼기, 서비스와 같음). 비우면 true
     */
    public record Request(
            String provider,
            String model,
            String voice,
            Double speed,
            String instructions,
            Double stability,
            Double similarityBoost,
            Double style,
            Boolean speakerBoost,
            String languageCode,
            Long characterId,
            String raw,
            String text,
            String voiceLine,
            String tags,
            Boolean clean) {}

    /**
     * @param audio mp3 base64. 실패하면 null
     * @param sent 공급자에 실제로 보낸 글 (태그 포함)
     * @param error 실패 이유 (공급자 오류 본문). 성공이면 null
     */
    public record Result(
            String audio,
            String sent,
            String provider,
            String model,
            String voice,
            String tags,
            long millis,
            int bytes,
            String error) {}

    /** 지금 운영 설정과 키 (값은 안 보냄, 있는지만) */
    public record Info(
            String provider,
            boolean openaiKey,
            boolean elevenlabsKey,
            String openaiModel,
            String openaiVoice,
            String elevenlabsModel,
            String elevenlabsVoice,
            double stability,
            double similarityBoost,
            double style,
            boolean speakerBoost,
            String languageCode) {}

    /**
     * 메이트 목소리 행(characters.tts_*)과 목소리 태그
     *
     * @param provider 서비스에서 이 메이트가 실제로 쓰는 공급자 (ADR 0046: 모델로 고름, 그 키가 없으면 기본)
     */
    public record Mate(
            long characterId,
            String provider,
            String ttsVoice,
            String ttsModel,
            String ttsInstructions,
            List<CharacterContent.Voice.Tag> delivery,
            List<CharacterContent.Voice.Tag> sounds) {}
}
