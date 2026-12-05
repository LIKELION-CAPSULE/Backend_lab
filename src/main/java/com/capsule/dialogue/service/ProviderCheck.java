package com.capsule.dialogue.service;

import com.capsule.dialogue.api.DialogueEvents.ProvidersChecked;
import com.capsule.dialogue.client.LlmGateway;
import com.capsule.dialogue.client.TtsClient;
import java.util.ArrayList;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/**
 * 서버 시작 점검 (ADR 0060): 뜬 뒤 LLM 공급자마다 키가 살아 있는지 실제로 불러 보고 결과를 이벤트로 (ops가 #장애에 '서버가 떴습니다'와 함께).
 * 공급자 호출이 느려도 준비 완료를 늦추지 않게 따로 돈다. 음성은 글자 요금이라 부르지 않고 기본 공급자만 적는다
 */
@Component
@RequiredArgsConstructor
public class ProviderCheck {

    private final LlmGateway llm;
    private final TtsClient tts;
    private final ApplicationEventPublisher events;

    @EventListener(ApplicationReadyEvent.class)
    public void onReady() {
        Thread.ofVirtual().name("provider-check").start(this::check);
    }

    void check() {
        List<String> lines = new ArrayList<>();
        try {
            lines.addAll(llm.ping());
        } catch (RuntimeException e) {
            lines.add("❌ LLM 점검 실패: " + e.getClass().getSimpleName());
        }
        lines.add("🔈 음성 기본 " + tts.name() + " (시험 합성은 안 함)");
        events.publishEvent(new ProvidersChecked(lines));
    }
}
