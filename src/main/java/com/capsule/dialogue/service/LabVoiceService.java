package com.capsule.dialogue.service;

import com.capsule.content.api.ContentTypes.VoiceInfo;
import com.capsule.content.api.VoiceQuery;
import com.capsule.dialogue.client.ElevenLabsTtsClient;
import com.capsule.dialogue.client.FakeTtsClient;
import com.capsule.dialogue.client.OpenAiTtsClient;
import com.capsule.dialogue.client.RoutingTtsClient;
import com.capsule.dialogue.client.TtsClient;
import com.capsule.dialogue.client.TtsClient.Speech;
import com.capsule.dialogue.config.LlmProperties;
import com.capsule.dialogue.config.TtsConfig;
import com.capsule.dialogue.config.TtsProperties;
import com.capsule.dialogue.dto.CharacterContent;
import com.capsule.dialogue.dto.LabVoice;
import java.io.ByteArrayOutputStream;
import java.util.Base64;
import lombok.RequiredArgsConstructor;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Service;

/**
 * 실험실 음성 테스트 (ADR 0045): 요청마다 공급자를 새로 만들어 한 번 읽는다. 서비스의 TtsClient · 운영 설정은 그대로.
 * 실제 공급자는 유료라 실험실(로컬)에서만 부른다
 */
@Service
@RequiredArgsConstructor
public class LabVoiceService {

    private final TtsProperties tts;
    private final LlmProperties llm;
    private final Environment env;
    private final VoiceQuery mates;
    private final CharacterContents contents;
    /** 서비스가 쓰는 음성 클라이언트 (메이트가 실제로 어느 공급자를 쓰는지 보여 주려고만) */
    private final TtsClient service;

    public LabVoice.Info info() {
        TtsProperties.ElevenLabs e = tts.elevenlabs();
        return new LabVoice.Info(
                tts.provider(),
                llm.openai().hasKey(),
                !TtsConfig.elevenLabsKey(tts, env).isBlank(),
                tts.model(),
                tts.voice(),
                e.model(),
                e.voice(),
                e.stability(),
                e.similarityBoost(),
                e.style(),
                e.speakerBoost(),
                e.languageCode());
    }

    public LabVoice.Mate mate(long characterId) {
        VoiceInfo v = mates.voice(characterId).orElse(new VoiceInfo(null, null, null));
        CharacterContent.Voice tags =
                contents.find(characterId).map(CharacterContent::voice).orElse(CharacterContent.Voice.NONE);
        String provider = service instanceof RoutingTtsClient r && r.accepts(v.model())
                ? r.providerOf(v.model())
                : tts.provider();
        return new LabVoice.Mate(
                characterId, provider, v.voice(), v.model(), v.instructions(), tags.delivery(), tags.sounds());
    }

    public LabVoice.Result speak(LabVoice.Request r) {
        String provider = blank(r.provider()) ? tts.provider() : r.provider();
        String text = r.text();
        String voiceLine = r.voiceLine();
        if (!blank(r.raw())) {
            MateScene.Reply reply = MateScene.parse(r.raw());
            text = reply.line();
            if (blank(voiceLine)) voiceLine = reply.voice();
        }
        if (r.clean() == null || r.clean()) text = SpeechText.clean(text);
        if (blank(text)) return failed(provider, null, null, null, "읽을 글이 없어요 (지문 · 이모지만 있으면 읽기용 정리 뒤 비어요)");
        String tags =
                blank(r.tags()) ? picked(r.characterId(), voiceLine) : r.tags().strip();
        double speed = r.speed() == null ? 1.0 : r.speed();

        TtsClient client;
        String model;
        String voice;
        String sent = text;
        switch (provider) {
            case "fake" -> {
                client = new FakeTtsClient();
                model = "fake";
                voice = "fake";
            }
            case "openai" -> {
                if (!llm.openai().hasKey()) return failed(provider, null, null, tags, "OPENAI_API_KEY가 없어요");
                client = new OpenAiTtsClient(llm, tts);
                model = blank(r.model()) ? tts.model() : r.model();
                voice = blank(r.voice()) ? tts.voice() : r.voice();
            }
            case "elevenlabs" -> {
                String key = TtsConfig.elevenLabsKey(tts, env);
                if (key.isBlank()) return failed(provider, null, null, tags, "ELEVENLABS_API_KEY가 없어요 (.env.local)");
                TtsProperties.ElevenLabs d = tts.elevenlabs();
                model = blank(r.model()) ? d.model() : r.model();
                voice = blank(r.voice()) ? d.voice() : r.voice();
                if (blank(voice)) return failed(provider, model, null, tags, "목소리 ID를 넣어 주세요");
                client = new ElevenLabsTtsClient(
                        llm,
                        new TtsProperties.ElevenLabs(
                                "",
                                d.baseUrl(),
                                model,
                                voice,
                                r.stability() == null ? d.stability() : r.stability(),
                                r.similarityBoost() == null ? d.similarityBoost() : r.similarityBoost(),
                                r.style() == null ? d.style() : r.style(),
                                r.speakerBoost() == null ? d.speakerBoost() : r.speakerBoost(),
                                r.languageCode() == null
                                        ? d.languageCode()
                                        : r.languageCode().strip()),
                        key,
                        tts.httpTimeout()); // 서비스 음성과 같은 조각 한도 (LLM 한도 아님)
                if (tags != null && ElevenLabsTtsClient.readsTags(model)) sent = tags + " " + text;
            }
            default -> {
                return failed(provider, null, null, tags, "모르는 공급자: " + provider);
            }
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        long start = System.nanoTime();
        try {
            client.speak(new Speech(text, voice, speed, blankToNull(r.instructions()), model, tags), out::writeBytes);
        } catch (RuntimeException e) {
            return new LabVoice.Result(
                    null,
                    sent,
                    provider,
                    model,
                    voice,
                    tags,
                    (System.nanoTime() - start) / 1_000_000,
                    0,
                    e.getMessage());
        }
        return new LabVoice.Result(
                Base64.getEncoder().encodeToString(out.toByteArray()),
                sent,
                provider,
                model,
                voice,
                tags,
                (System.nanoTime() - start) / 1_000_000,
                out.size(),
                null);
    }

    /** '목소리:' 줄 → 그 메이트의 태그 (서비스와 같은 규칙: 말투 + 소리, 한 문장이라 둘 다 앞에) */
    private String picked(Long characterId, String voiceLine) {
        if (characterId == null || blank(voiceLine)) return null;
        CharacterContent.Voice.Picked p = contents.find(characterId)
                .map(c -> c.voice().pick(voiceLine))
                .orElse(CharacterContent.Voice.Picked.NONE);
        String t = (p.sound() + " " + p.delivery()).strip();
        return t.isEmpty() ? null : t;
    }

    private static LabVoice.Result failed(String provider, String model, String voice, String tags, String why) {
        return new LabVoice.Result(null, null, provider, model, voice, tags, 0, 0, why);
    }

    private static boolean blank(String s) {
        return s == null || s.isBlank();
    }

    private static String blankToNull(String s) {
        return blank(s) ? null : s;
    }
}
