package com.capsule.dialogue.client;

import java.util.Map;
import java.util.function.Consumer;

/**
 * 메이트마다 음성 공급자 고르기 (ADR 0046): Speech.model이 공급자를 정한다. eleven_ → ElevenLabs, 그 밖 → OpenAI, 없으면 기본 공급자.
 * 키가 있는 공급자만 들고 있다. 메이트 모델의 공급자가 없으면 accepts가 false라 VoiceStreams가 메이트 칸을 무시하고 기본으로 읽는다
 */
public class RoutingTtsClient implements TtsClient {

    private final String defaultProvider;
    private final Map<String, TtsClient> clients;

    /** @param clients 공급자 이름 → 클라이언트 (기본 공급자는 꼭 있어야 함) */
    public RoutingTtsClient(String defaultProvider, Map<String, TtsClient> clients) {
        if (!clients.containsKey(defaultProvider))
            throw new IllegalStateException("기본 음성 공급자 클라이언트가 없음: " + defaultProvider);
        this.defaultProvider = defaultProvider;
        this.clients = Map.copyOf(clients);
    }

    /** 기본 공급자 이름 (로그 · 실험실) */
    @Override
    public String name() {
        return defaultProvider;
    }

    /** 모델 이름 → 공급자. 비었으면 기본 */
    public String providerOf(String model) {
        if (model == null || model.isBlank()) return defaultProvider;
        if (model.equals("fake")) return "fake";
        return model.startsWith(ElevenLabsTtsClient.MODEL_PREFIX) ? "elevenlabs" : "openai";
    }

    /** 그 모델의 공급자를 이 서버에서 쓸 수 있는지 (키가 있는지) */
    @Override
    public boolean accepts(String model) {
        return clients.containsKey(providerOf(model));
    }

    public java.util.Set<String> available() {
        return clients.keySet();
    }

    @Override
    public void speak(Speech speech, Consumer<byte[]> onChunk) {
        TtsClient c = clients.get(providerOf(speech.model()));
        if (c == null) c = clients.get(defaultProvider); // accepts로 걸러서 보통 안 옴
        c.speak(speech, onChunk);
    }
}
