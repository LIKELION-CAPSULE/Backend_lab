package com.capsule.dialogue.client;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.capsule.dialogue.client.TtsClient.Speech;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import org.junit.jupiter.api.Test;

/** 메이트마다 음성 공급자 (ADR 0046): 모델 이름이 공급자를 고르고, 비면 기본, 키 없는 공급자는 accepts false */
class RoutingTtsClientTest {

    final List<String> used = new ArrayList<>();

    TtsClient named(String name) {
        return new TtsClient() {
            @Override
            public String name() {
                return name;
            }

            @Override
            public void speak(Speech speech, Consumer<byte[]> onChunk) {
                used.add(name);
            }
        };
    }

    @Test
    void theModelPicksTheProviderAndBlankIsTheDefault() {
        RoutingTtsClient r = new RoutingTtsClient(
                "openai", Map.of("openai", named("openai"), "elevenlabs", named("elevenlabs"), "fake", named("fake")));
        r.speak(new Speech("알지.", "v", 1, null, "eleven_v4_turbo"), b -> {});
        r.speak(new Speech("알지.", "coral", 1, null, "gpt-4o-mini-tts"), b -> {});
        r.speak(new Speech("알지.", null, 1, null, null), b -> {});
        assertThat(used).containsExactly("elevenlabs", "openai", "openai");
        assertThat(r.name()).isEqualTo("openai");
    }

    @Test
    void aProviderWithoutKeyIsNotAccepted() {
        // ElevenLabs 키가 없는 서버: 채린 행이 eleven_ 모델이어도 메이트 칸을 무시하고 기본으로 (VoiceStreams가 accepts로 거름)
        RoutingTtsClient r = new RoutingTtsClient("openai", Map.of("openai", named("openai")));
        assertThat(r.accepts("eleven_v4_turbo")).isFalse();
        assertThat(r.accepts("tts-1")).isTrue();
        assertThat(r.accepts(null)).isTrue();
        assertThatThrownBy(() -> new RoutingTtsClient("elevenlabs", Map.of("openai", named("openai"))))
                .isInstanceOf(IllegalStateException.class);
    }
}
