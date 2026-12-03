package com.capsule.dialogue.service;

import com.capsule.content.api.ContentTypes.VoiceInfo;
import com.capsule.content.api.VoiceQuery;
import com.capsule.dialogue.api.DialogueEvents.VoiceFailed;
import com.capsule.dialogue.client.TtsClient;
import com.capsule.dialogue.client.TtsClient.Speech;
import com.capsule.dialogue.config.TtsProperties;
import com.capsule.dialogue.dto.CharacterContent;
import com.capsule.user.api.UserSettingsQuery;
import java.io.ByteArrayOutputStream;
import java.time.Duration;
import java.util.Optional;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.function.Predicate;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Component;

/** 답장 음성 열기 (api.md 28 '음성', ADR 0034): 설정 voiceEnabled · 말 빠르기 · 메이트 목소리를 모아 VoiceStream을 만든다 */
@Component
public class VoiceStreams {

    private static final org.slf4j.Logger log = org.slf4j.LoggerFactory.getLogger(VoiceStreams.class);

    /** 음성 자리를 이만큼 못 얻으면 그 조각은 실패 (글만 나감, 명세 28 audio_end complete false) */
    private static final Duration SLOT_WAIT = Duration.ofSeconds(5);

    /** 공급자를 감싼 것: 동시 요청 상한(ADR 0056) · 실패 신호. 답장 · 반응 음성이 모두 이걸 쓴다 */
    private final TtsClient tts;

    private final TtsProperties props;
    private final UserSettingsQuery settings;
    private final VoiceQuery mates;

    /**
     * @param maxConcurrency 이 서버에서 동시에 부르는 음성 요청 수. 공급자 요금제의 동시 요청 한도를 서버 대수로 나눈 값보다 작게
     *     (넘으면 공급자가 429로 거절해 그 턴은 글만 나간다)
     */
    public VoiceStreams(
            TtsClient tts,
            TtsProperties props,
            UserSettingsQuery settings,
            VoiceQuery mates,
            ApplicationEventPublisher publisher,
            @Value("${capsule.tts.max-concurrency:8}") int maxConcurrency) {
        this.tts = new Gated(tts, new Semaphore(maxConcurrency), publisher);
        this.props = props;
        this.settings = settings;
        this.mates = mates;
    }

    /** 동시 요청 상한과 실패 신호 (DialogueEvents.VoiceFailed: 운영 신호가 5분 창으로 세어 급증이면 #장애) */
    private record Gated(TtsClient inner, Semaphore slots, ApplicationEventPublisher publisher) implements TtsClient {

        @Override
        public String name() {
            return inner.name();
        }

        @Override
        public boolean accepts(String model) {
            return inner.accepts(model);
        }

        @Override
        public void speak(Speech speech, java.util.function.Consumer<byte[]> onChunk) {
            boolean got;
            try {
                got = slots.tryAcquire(SLOT_WAIT.toMillis(), TimeUnit.MILLISECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException("음성 자리 기다리다 멈춤", e);
            }
            if (!got) {
                failed("BUSY");
                throw new IllegalStateException("음성 동시 요청 자리가 " + SLOT_WAIT + " 안에 안 남");
            }
            try {
                inner.speak(speech, onChunk);
            } catch (VoiceStream.Closed e) {
                throw e; // 받는 쪽이 닫혀 멈춘 것: 공급자 실패가 아니다
            } catch (RuntimeException e) {
                failed(e.getClass().getSimpleName());
                throw e;
            } finally {
                slots.release();
            }
        }

        private void failed(String reason) {
            try {
                publisher.publishEvent(new VoiceFailed(inner.name(), reason));
            } catch (RuntimeException e) {
                log.debug("음성 실패 신호를 못 보냄: {}", e.toString());
            }
        }
    }

    /** 설정 29 voiceEnabled (끄면 크레딧도 들지 않음) */
    public boolean enabled(long userId) {
        return settings.settings(userId).voiceEnabled();
    }

    /**
     * 목소리 · 모델 · 말투 지시는 메이트 데이터(ADR 0036, '목소리 듣기' 샘플과 같은 값). 비어 있는 칸은 운영 설정 capsule.tts.
     * 말 빠르기(29)는 말투 지시 뒤에 붙인다
     */
    /** @param tags 메이트의 목소리 태그 (ADR 0045). 답의 '목소리:' 줄 이름 → 태그 */
    public VoiceStream open(
            long userId, long mateId, CharacterContent.Voice tags, Predicate<VoiceStream.AudioChunk> sink) {
        Speech s = speech(userId, mateId, null, null);
        return new VoiceStream(
                tts, s.voice(), s.model(), s.speed(), s.instructions(), tags, props.firstClauseMin(), sink);
    }

    /**
     * 짧은 대사 한 번에 (api.md 19 '음성', 반응 대사 · 말 걸기): 28과 같은 목소리 · 빠르기 · 읽기용 정리로 mp3 전체.
     * 읽을 게 없으면(지문 · 이모지뿐) 빈 값, 공급자가 실패하면 예외
     *
     * @param picked 답의 '목소리:' 줄로 고른 태그 (한 문장이라 말투 · 소리 둘 다 앞에)
     */
    public Optional<byte[]> speakOnce(long userId, long mateId, String text, CharacterContent.Voice.Picked picked) {
        String spoken = SpeechText.clean(text);
        if (spoken == null || spoken.isBlank()) return Optional.empty();
        String t = picked == null ? "" : (picked.sound() + " " + picked.delivery()).strip();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        tts.speak(speech(userId, mateId, spoken, t.isEmpty() ? null : t), out::writeBytes);
        return out.size() == 0 ? Optional.empty() : Optional.of(out.toByteArray());
    }

    private Speech speech(long userId, long mateId, String text, String tags) {
        String speed = settings.settings(userId).voiceSpeed();
        // 메이트 모델이 공급자를 고른다 (ADR 0046). 그 공급자 키가 서버에 없으면 메이트 칸을 통째로 무시하고 기본 공급자 · 기본 목소리
        VoiceInfo saved = mates.voice(mateId).orElse(NONE);
        VoiceInfo mate = tts.accepts(saved.model()) ? saved : NONE;
        if (mate == NONE && saved != NONE)
            log.warn("메이트 {} 목소리 모델 {}의 공급자 키가 서버에 없어 기본 목소리로 읽는다", mateId, saved.model());
        String model = blank(mate.model()) ? null : mate.model();
        // 모델로 공급자를 골랐는데 목소리가 비었으면 null: 그 공급자의 기본 목소리 (기본 공급자 목소리를 다른 공급자에 보내지 않게)
        String voice = !blank(mate.voice()) ? mate.voice() : model == null ? props.voiceFor(mateId) : null;
        String base = blank(mate.instructions()) ? props.instructions() : mate.instructions();
        // 어느 목소리로 읽었는지 (목소리를 바꾼 뒤 확인용). 비었으면 그 공급자의 기본 목소리
        log.info("음성: 메이트 {} 목소리 {} 모델 {}", mateId, voice == null ? "(기본)" : voice, model == null ? "(기본)" : model);
        return new Speech(text, voice, speed(speed), instructions(base, speed), model, tags);
    }

    private static final VoiceInfo NONE = new VoiceInfo(null, null, null);

    private static boolean blank(String s) {
        return s == null || s.isBlank();
    }

    public Duration waitAfterDone() {
        return props.waitAfterDone();
    }

    /** 29 voiceSpeed → tts-1 계열 speed */
    static double speed(String voiceSpeed) {
        return switch (voiceSpeed == null ? "NORMAL" : voiceSpeed) {
            case "SLOW" -> 0.85;
            case "FAST" -> 1.2;
            default -> 1.0;
        };
    }

    /** speed를 받지 않는 모델(gpt-4o-mini-tts)은 말투 지시로 빠르기를 전한다 */
    static String instructions(String base, String voiceSpeed) {
        String pace = switch (voiceSpeed == null ? "NORMAL" : voiceSpeed) {
            case "SLOW" -> "조금 천천히 말한다.";
            case "FAST" -> "조금 빠르게 말한다.";
            default -> "";
        };
        String joined = ((base == null ? "" : base.strip()) + " " + pace).strip();
        return joined.isEmpty() ? null : joined;
    }
}
