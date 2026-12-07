package com.capsule.dialogue.client;

import com.capsule.common.settings.RuntimeSettings;
import com.capsule.dialogue.api.DialogueEvents.LlmCalled;
import com.capsule.dialogue.config.LlmProperties;
import com.capsule.dialogue.domain.LlmUsage;
import com.capsule.dialogue.dto.LlmContext;
import com.capsule.dialogue.dto.LlmPurpose;
import com.capsule.dialogue.dto.ProviderRequest;
import com.capsule.dialogue.repository.LlmUsageRepository;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Component;

/**
 * LLM 호출의 유일한 입구 (ADR 0022). 서비스·실험실은 용도(LlmPurpose)만 말하고, 여기서
 * ① 공급자·모델·한도를 정하고(설정 + 실험 덮어쓰기) ② 실패하면 재시도 → 대체 공급자 ③ 호출마다 llm_usages에 기록한다.
 * 기록이 실패해도 호출 결과는 그대로 돌려준다. 설정은 호출마다 지금 값(실험실 '운영 설정'에서 바꾼 값, ADR 0026)을 읽는다.
 */
@Component
public class LlmGateway {

    private static final Logger log = LoggerFactory.getLogger(LlmGateway.class);

    private final Map<String, LlmProvider> providers;
    private final RuntimeSettings<LlmProperties> props;
    private final LlmUsageRepository usages;
    private final Clock clock;
    private final LangfuseExporter langfuse;
    private final ApplicationEventPublisher publisher;

    public LlmGateway(
            List<LlmProvider> providers,
            RuntimeSettings<LlmProperties> props,
            LlmUsageRepository usages,
            Clock clock,
            LangfuseExporter langfuse,
            ApplicationEventPublisher publisher) {
        this.providers = providers.stream().collect(Collectors.toMap(LlmProvider::name, Function.identity()));
        this.props = props;
        this.usages = usages;
        this.clock = clock;
        this.langfuse = langfuse;
        this.publisher = publisher;
        provider(props.defaults().provider()); // 설정 오타는 앱 시작 때 잡는다
    }

    /**
     * 장애 때 지금 어느 공급자로 도는지 로그 한 줄로 보이게 (2026-11-30: 대체 공급자가 기본과 같아 대체가 없던 것을 늦게 알았다).
     * 지금 값으로: 용도별 공급자(routes[].provider)는 실험실 '운영 설정'이 덮을 수 있다
     */
    @org.springframework.context.event.EventListener(org.springframework.boot.context.event.ApplicationReadyEvent.class)
    public void logProviders() {
        LlmProperties s = props.current();
        Map<LlmPurpose, String> routed = new java.util.TreeMap<>();
        s.routes().forEach((purpose, r) -> {
            if (present(r.provider())) routed.put(purpose, r.provider());
        });
        log.info(
                "LLM 공급자: 기본 {}, 대체 {}, 용도별 {}",
                s.provider(),
                present(s.fallbackProvider()) ? s.fallbackProvider() : "없음",
                routed);
    }

    public Llm.Result complete(
            LlmPurpose purpose,
            List<Llm.SystemBlock> system,
            List<Llm.ChatTurn> messages,
            LlmContext ctx,
            Consumer<String> onText) {
        return complete(purpose, system, messages, ctx, onText, null);
    }

    /** @param schema 답의 JSON 스키마 (구조화 출력, ADR 0050). 공급자가 이 모양 · enum 밖으로 못 쓰게 막는다 */
    public Llm.Result complete(
            LlmPurpose purpose,
            List<Llm.SystemBlock> system,
            List<Llm.ChatTurn> messages,
            LlmContext ctx,
            Consumer<String> onText,
            tools.jackson.databind.JsonNode schema) {
        // 호출 한 번은 한 사본으로: 저장하는 순간에 걸쳐도 용도(옛 값) · 모델(새 값)이 섞여 깨지지 않게
        LlmProperties settings = props.current();
        LlmProperties.Route route = settings.route(purpose);
        String primary = primary(settings, ctx, route);
        LlmCallException last = null;
        // 화면에 글이 나간 스트림은 다시 부르지 않는다: 같은 onText로 처음부터 다시 흘리면 화면 글이 되감기고 비용이 두 배다.
        // 받는 쪽이 화면에 나갔는지 알면(TextSink) 그 값으로: 숨긴 칸(표정 줄)만 온 때는 대체 공급자로 넘어가도 된다
        java.util.concurrent.atomic.AtomicBoolean received = new java.util.concurrent.atomic.AtomicBoolean();
        Consumer<String> sink = onText == null
                ? null
                : text -> {
                    received.set(true);
                    onText.accept(text);
                };
        java.util.function.BooleanSupplier streamed =
                onText instanceof Llm.TextSink shown ? shown::shown : received::get;
        for (String name : order(settings, ctx, route)) {
            LlmProvider provider = provider(name);
            String model = !name.equals(primary)
                    ? settings.model(name, route)
                    : ctx.model() != null
                            ? ctx.model()
                            : purpose == LlmPurpose.CHAT && ctx.chatModel() != null
                                    ? ctx.chatModel() // 고급 모드 답장 (2026-11-23)
                                    : settings.model(name, route);
            LlmProperties.Provider p = settings.providerSettings(name);
            ProviderRequest req = new ProviderRequest(
                    purpose,
                    model,
                    system,
                    messages,
                    ctx.maxTokens() != null ? ctx.maxTokens() : route.maxTokens(),
                    ctx.temperature() != null ? ctx.temperature() : route.temperature(),
                    p == null ? null : p.reasoningEffort(),
                    p == null ? null : p.thinkingFor(model), // 표에 없는 모델(실험에서 고정한 모델 등)은 null = 안 보냄
                    schema);
            for (int attempt = 0; ; attempt++) {
                if (ctx.deadline() != null && !Instant.now(clock).isBefore(ctx.deadline())) {
                    // 서비스가 이미 대체 대사로 넘어갔다: 결과가 버려질 호출은 시작하지 않는다 (기록할 호출도 없음)
                    throw last != null ? last : LlmCallException.deadlinePassed(name);
                }
                long t0 = System.nanoTime();
                Llm.Result r;
                try {
                    r = provider.complete(req, sink);
                } catch (LlmCallException e) {
                    record(ctx, req, name, null, e.getMessage(), t0);
                    last = e;
                    if (streamed.getAsBoolean()) throw e; // 서비스가 대체 대사로 (재시도 · 대체 공급자 없이)
                    if (!e.retryable() || attempt >= settings.maxRetries()) break;
                    pause();
                    continue;
                } catch (RuntimeException e) {
                    record(ctx, req, name, null, e.toString(), t0);
                    last = LlmCallException.unexpected(name, e);
                    if (streamed.getAsBoolean()) throw last;
                    break;
                }
                if (LlmCallException.REFUSAL.equals(r.stopReason())) {
                    // 거절은 다른 공급자로 넘기지 않는다: 안전 판단을 우회하게 되므로 바로 대체 대사로
                    record(ctx, req, name, r, LlmCallException.REFUSAL, t0);
                    throw LlmCallException.refusal(name);
                }
                record(ctx, req, name, r, null, t0);
                return r;
            }
        }
        throw last;
    }

    /** 공급자 이름 → 부를 수 있는지 (실험실 화면) */
    public Map<String, Boolean> readiness() {
        return providers.values().stream().collect(Collectors.toMap(LlmProvider::name, LlmProvider::ready));
    }

    public String defaultProvider() {
        return props.current().provider();
    }

    /** 실험 고정 > 용도의 공급자(예: DECIDE → jev) > 기본 공급자 */
    private static String primary(LlmProperties settings, LlmContext ctx, LlmProperties.Route route) {
        if (ctx.provider() != null) return ctx.provider();
        return present(route.provider()) ? route.provider() : settings.provider();
    }

    /**
     * 실험에서 공급자를 고정했으면 대체 공급자로 넘기지 않는다 (비교 실험이 섞이지 않게).
     * 용도의 공급자가 실패하면 기본 공급자 → 대체 공급자 순서로 한 번씩 (예: Jev가 죽어도 LLM이 결정한다)
     */
    private static List<String> order(LlmProperties settings, LlmContext ctx, LlmProperties.Route route) {
        String primary = primary(settings, ctx, route);
        if (ctx.provider() != null) return List.of(primary);
        return java.util.stream.Stream.of(primary, settings.provider(), settings.fallbackProvider())
                .filter(LlmGateway::present)
                .distinct()
                .toList();
    }

    private static boolean present(String s) {
        return s != null && !s.isBlank();
    }

    /** 점검 호출: 결정(DECIDE) 모양이라 Jev도 받는다 */
    private static final String PING = "{\"state\":\"ping\",\"questions\":{\"ping\":{\"instructions\":\"ping\","
            + "\"criteria\":{\"OK\":\"ok\",\"NO\":\"no\"}}}}";

    /**
     * 서버 시작 점검 (ADR 0060): 지금 쓰는 공급자(기본 · 대체 · 용도별)마다 작은 결정 호출 한 번 → "✅/❌/⚠️ LLM 이름 (역할)" 한 줄씩.
     * llm_usages에 남기지 않는다 (서비스 비용 · 실패가 아님)
     */
    public List<String> ping() {
        LlmProperties s = props.current();
        Map<String, String> roles = new java.util.LinkedHashMap<>();
        roles.put(s.provider(), "기본");
        if (present(s.fallbackProvider())) roles.merge(s.fallbackProvider(), "대체", (a, b) -> a + " · " + b);
        new java.util.TreeMap<>(s.routes()).forEach((purpose, r) -> {
            if (present(r.provider())) roles.merge(r.provider(), purpose.name(), (a, b) -> a + " · " + b);
        });
        List<String> lines = new java.util.ArrayList<>();
        roles.forEach((name, role) -> lines.add(ping(s, name, "LLM " + name + " (" + role + ")")));
        return lines;
    }

    private String ping(LlmProperties s, String name, String label) {
        if ("fake".equals(name)) return "⚠️ " + label + ": 가짜 답 (CAPSULE_LLM_PROVIDER 확인)";
        try {
            LlmProvider p = provider(name);
            if (!p.ready()) return "❌ " + label + ": 키 없음";
            p.complete(
                    new ProviderRequest(
                            LlmPurpose.DECIDE,
                            s.model(name, s.route(LlmPurpose.DECIDE)),
                            List.of(new Llm.SystemBlock("ping", false)),
                            List.of(new Llm.ChatTurn("user", PING)),
                            200,
                            null,
                            null,
                            null),
                    null);
            return "✅ " + label + p.note();
        } catch (RuntimeException e) {
            String why = String.valueOf(e.getMessage());
            return "❌ " + label + ": " + (why.length() > 120 ? why.substring(0, 120) + "…" : why);
        }
    }

    private LlmProvider provider(String name) {
        LlmProvider p = providers.get(name);
        if (p == null) throw new IllegalStateException("모르는 LLM 공급자: " + name + " (있는 것: " + providers.keySet() + ")");
        return p;
    }

    private void record(LlmContext ctx, ProviderRequest req, String provider, Llm.Result r, String error, long t0) {
        Llm.Usage u = r != null ? r.usage() : Llm.Usage.ZERO;
        Llm.Price price = props.current().price(req.model());
        double cost = price == null ? 0 : price.cost(u);
        boolean content = props.current().logContent() || !LlmContext.APP.equals(ctx.source());
        int ms = (int) (r != null ? r.totalMs() : LlmHttp.msSince(t0));
        try {
            Instant end = Instant.now(clock);
            langfuse.generation(
                    ctx,
                    req.purpose().name(),
                    provider,
                    req.model(),
                    content ? LlmJson.write(req) : null,
                    content && r != null ? r.text() : null,
                    u,
                    cost,
                    end.minusMillis(ms),
                    end,
                    r != null ? r.ttftMs() : null,
                    error);
        } catch (RuntimeException e) {
            log.warn("Langfuse 기록 실패 (호출 결과는 그대로 씀)", e);
        }
        try {
            usages.save(new LlmUsage(
                    ctx.userId(),
                    ctx.sessionId(),
                    req.purpose().name(),
                    ctx.source(),
                    ctx.traceId(),
                    provider,
                    req.model(),
                    error,
                    r != null ? r.stopReason() : null,
                    u.input(),
                    u.output(),
                    u.cacheRead(),
                    u.cacheWrite(),
                    BigDecimal.valueOf(cost).setScale(6, RoundingMode.HALF_UP),
                    ms,
                    r != null && r.ttftMs() != null ? r.ttftMs().intValue() : null,
                    ctx.promptVersionIds(),
                    content ? LlmJson.write(req) : null,
                    content && r != null ? r.text() : null,
                    Instant.now(clock)));
        } catch (RuntimeException e) {
            log.warn("llm_usages 기록 실패 (호출 결과는 그대로 씀)", e);
        }
        try {
            // 운영 신호 (ADR 0056): 하루 비용 · 실패 셈. 실험실 · 평가 호출은 서비스 비용이 아니라 뺀다
            if (LlmContext.APP.equals(ctx.source()))
                publisher.publishEvent(
                        new LlmCalled(req.purpose().name(), req.model(), cost, error != null, provider, error));
        } catch (RuntimeException e) {
            log.debug("LLM 호출 신호 실패 (호출 결과는 그대로 씀): {}", e.toString());
        }
    }

    private void pause() {
        try {
            Thread.sleep(props.current().retryBackoff());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
