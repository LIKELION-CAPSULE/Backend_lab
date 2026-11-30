package com.capsule.dialogue.config;

import static com.capsule.common.settings.RuntimeSettings.require;

import com.capsule.common.settings.RuntimeSettings;
import com.capsule.dialogue.dto.LlmPurpose;
import com.capsule.dialogue.service.ChatPipeline;
import java.time.Duration;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.json.JsonMapper;

/**
 * 실험실 '운영 설정'에서 바꿀 수 있는 대화 · LLM 설정 (ADR 0026). 저장하면 다음 호출부터 서비스에 들어간다.
 * 열지 않는 칸: 시작할 때만 읽는 것(캐시 크기 · 시간, HTTP 한도), 바꾸면 위험한 것(API 키 · 공급자 주소 · 버전 헤더),
 * 개인정보 결정(log-content: 실제 사용자 대화 원문 저장), 실험실 자체(lab).
 */
@Configuration
public class DialogueSettingsConfig {

    private static final String TABLE = "dialogue_settings";

    /**
     * 새 칸을 열 때는 그 값을 매번 읽는지(시작할 때 한 번 읽어 들고 있지 않은지) 먼저 본다.
     * 기본 · 대체 공급자(provider · fallbackProvider)는 열지 않는다: 환경변수(Railway) 하나로 정한다 (2026-11-30 승희).
     * 실험실 저장값이 환경변수를 말없이 덮어 장애 원인을 못 찾았다. 예전에 저장한 값은 RuntimeSettings가 경고하고 무시한다
     */
    private static final List<String> LLM_PATHS = List.of(
            "maxRetries",
            "retryBackoff",
            "routes",
            "anthropic.models",
            "anthropic.thinking",
            "openai.models",
            "openai.reasoningEffort",
            "jev.models",
            "prices");

    private static final Set<String> PROVIDERS = Set.of("fake", "anthropic", "openai");
    private static final Set<String> THINKING_TYPES = Set.of("disabled", "between_tools", "adaptive");
    private static final Set<String> EFFORTS = Set.of("low", "medium", "high", "xhigh", "max");
    /** OpenAI reasoning_effort (모델마다 받는 값이 다르다: 5.1 이후는 minimal 대신 none) */
    private static final Set<String> REASONING_EFFORTS = Set.of("none", "minimal", "low", "medium", "high", "xhigh");

    @Bean
    public RuntimeSettings<DialogueProperties> dialogueSettings(
            JdbcTemplate jdbc, JsonMapper json, DialogueProperties yml) {
        return RuntimeSettings.stored(
                jdbc,
                json,
                TABLE,
                "dialogue",
                yml,
                DialogueProperties.class,
                // 캐시 둘은 만들 때 한 번만 읽고, away-intensity-max는 프론트와의 요청 검사 계약(명세 19 "1~3 밖이면 400")
                RuntimeSettings.allExcept(
                        DialogueProperties.class, "contentCacheTtl", "contentMaxCursors", "awayIntensityMax"),
                DialogueSettingsConfig::checkDialogue);
    }

    @Bean
    public RuntimeSettings<LlmProperties> llmSettings(JdbcTemplate jdbc, JsonMapper json, LlmProperties yml) {
        return RuntimeSettings.stored(
                jdbc, json, TABLE, "llm", yml, LlmProperties.class, LLM_PATHS, v -> checkLlm(v, yml));
    }

    /** 나누기 · 잘라 내기 · 기다리기가 깨지지 않을 범위만 본다. 값이 좋은지는 실험실에서 */
    public static void checkDialogue(DialogueProperties v) {
        require(
                in(Set.of(ChatPipeline.SCENE, ChatPipeline.SIMPLE), v.chatPipeline()),
                "chatPipeline",
                "SCENE · SIMPLE");
        require(v.emotions() != null && !v.emotions().isEmpty(), "emotions", "하나 이상");
        require(v.reactionLlmTriggers() != null, "reactionLlmTriggers", "목록 (비우려면 [])");
        require(v.chatScores() != null, "chatScores", "표 (비우려면 {})");
        ratio(v.signalMinConfidence(), "signalMinConfidence");
        ratio(v.severeMinConfidence(), "severeMinConfidence");
        atLeast(v.chatRepeatWindow(), 1, "chatRepeatWindow");
        atLeast(v.memoryMax(), 1, "memoryMax");
        atLeast(v.recapMax(), 1, "recapMax");
        atLeast(v.messageLimit(), 1, "messageLimit");
        atLeast(v.awayIntensityMax(), 1, "awayIntensityMax");
        atLeast(v.historyLines(), 1, "historyLines");
        atLeast(v.chatRepeatLimit(), 0, "chatRepeatLimit");
        atLeast(v.reactionContextLines(), 0, "reactionContextLines");
        atLeast(v.signalContextLines(), 0, "signalContextLines");
        positive(v.llmBudget(), "llmBudget");
        positive(v.inFlightWait(), "inFlightWait");
        positive(v.inFlightPoll(), "inFlightPoll");
        positive(v.messageLimitWindow(), "messageLimitWindow");
        positive(v.factPickWait(), "factPickWait");
        // 재전송 대기는 답장(llm-budget) + 저장보다 길어야 하고, 사실 고르기는 답장 안에서 끝나야 한다
        require(v.inFlightWait().compareTo(v.llmBudget()) > 0, "inFlightWait", "llm-budget보다 길게");
        require(v.factPickWait().compareTo(v.llmBudget()) < 0, "factPickWait", "llm-budget보다 짧게");
        require(v.replyMinSentences() >= 1 && v.replyMinSentences() <= 10, "replyMinSentences", "1~10");
        require(
                v.replyMaxSentences() >= v.replyMinSentences() && v.replyMaxSentences() <= 10,
                "replyMaxSentences",
                "최소 문장 수 이상, 10 이하");
    }

    /**
     * 공급자 이름 · 등급 → 모델이 다 맞는지 (틀리면 호출마다 실패해서 대체 대사만 나간다).
     * yml과 다른 공급자로 바꿀 때만 키가 있는지 본다: 키 없는 로컬에서도 다른 칸은 바꿀 수 있게
     */
    public static void checkLlm(LlmProperties v, LlmProperties yml) {
        require(in(PROVIDERS, v.provider()), "provider", "fake · anthropic · openai");
        require(!"fake".equals(v.provider()) || "fake".equals(yml.provider()), "provider", "실제 LLM 서버를 가짜로 바꿀 수 없음");
        String fallback = v.fallbackProvider();
        require(
                blank(fallback)
                        || in(PROVIDERS, fallback)
                                && (!"fake".equals(fallback) || fallback.equals(yml.fallbackProvider())),
                "fallbackProvider",
                "비움 · anthropic · openai");
        // 같으면 대체가 없는 것과 같다 (LlmGateway가 겹치는 공급자를 한 번만 부름. 2026-11-30 장애: 둘 다 openai, 키가 틀림)
        require(blank(fallback) || !fallback.equals(v.provider()), "fallbackProvider", "기본 공급자와 다른 공급자 (같으면 대체가 없음)");
        require(v.maxRetries() >= 0 && v.maxRetries() <= 3, "maxRetries", "0~3");
        require(
                v.retryBackoff() != null
                        && !v.retryBackoff().isNegative()
                        && v.retryBackoff().compareTo(Duration.ofSeconds(2)) <= 0,
                "retryBackoff",
                "0~2초 (예: PT0.3S)");
        require(
                v.routes() != null && v.routes().keySet().containsAll(Arrays.asList(LlmPurpose.values())),
                "routes",
                "용도 전부");
        v.routes().forEach((purpose, r) -> {
            String path = "routes";
            require(r != null && r.maxTokens() > 0, path, purpose + " max-tokens는 1 이상");
            LlmProperties.Route before = yml.routes().get(purpose);
            String ymlProvider = before == null ? null : before.provider();
            require(
                    blank(r.provider())
                            || in(Set.of("anthropic", "openai", "jev"), r.provider())
                            || r.provider().equals(ymlProvider), // fake는 yml이 fake일 때만 (가짜 대사가 화면에 나가지 않게)
                    path,
                    purpose + " provider는 비움 · anthropic · openai · jev");
            requireKey(r.provider(), ymlProvider, yml, path);
            Stream.of(r.provider(), v.provider(), fallback)
                    .filter(p -> !blank(p))
                    .forEach(p -> require(
                            modelOf(v, p, r) != null, path, purpose + ": " + p + "에 등급 " + r.tier() + " 모델이 없음"));
        });
        requireKey(v.provider(), yml.provider(), yml, "provider");
        requireKey(fallback, yml.fallbackProvider(), yml, "fallbackProvider");
        String effort = v.openai() == null ? null : v.openai().reasoningEffort();
        require(blank(effort) || in(REASONING_EFFORTS, effort), "openai.reasoningEffort", "비움 · " + REASONING_EFFORTS);
        if (v.anthropic() != null && v.anthropic().thinking() != null)
            v.anthropic().thinking().forEach((model, t) -> {
                require(
                        blank(t.type()) || THINKING_TYPES.contains(t.type()),
                        "anthropic.thinking",
                        model + " type: " + THINKING_TYPES);
                require(
                        blank(t.effort()) || EFFORTS.contains(t.effort()),
                        "anthropic.thinking",
                        model + " effort: " + EFFORTS);
            });
    }

    /**
     * 키는 환경변수로만 들어오므로 yml(시작 때) 값으로 본다. 시작 때 yml 값 자체도 검사한다(예전엔 yml 값이면 건너뛰어
     * 기본 · 대체 공급자 키가 없어도 떴다). 키가 있는지만 본다 (맞는 키인지는 첫 호출에서)
     */
    private static void requireKey(String provider, String ymlValue, LlmProperties yml, String path) {
        if (blank(provider)) return;
        LlmProperties.Provider s = yml.providerSettings(provider);
        require(s == null || s.hasKey(), path, provider + " API 키가 이 서버에 없음 (Railway 변수)");
    }

    private static String modelOf(LlmProperties v, String provider, LlmProperties.Route r) {
        try {
            return v.model(provider, r);
        } catch (IllegalStateException e) {
            return null;
        }
    }

    /** Set.of(...).contains(null)은 NPE라서 (JSON null이 400이 아니라 500이 되지 않게) */
    private static boolean in(Set<String> values, String v) {
        return v != null && values.contains(v);
    }

    private static void atLeast(int n, int min, String path) {
        require(n >= min, path, min + " 이상");
    }

    private static void positive(Duration d, String path) {
        require(d != null && d.isPositive(), path, "0보다 긴 시간 (예: PT5S)");
    }

    private static void ratio(double x, String path) {
        require(x >= 0 && x <= 1, path, "0~1");
    }

    private static boolean blank(String s) {
        return s == null || s.isBlank();
    }
}
