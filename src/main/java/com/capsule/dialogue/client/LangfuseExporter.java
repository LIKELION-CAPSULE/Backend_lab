package com.capsule.dialogue.client;

import com.capsule.dialogue.dto.LlmContext;
import java.math.BigDecimal;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * LLM 호출을 Langfuse로 보낸다 (ADR 0038). llm_usages 기록과 같은 자리(LlmGateway.record)에서 부른다.
 * 호출 한 번 = generation 하나, 같은 traceId(대화 한 턴 · 평가 대본 하나)끼리 한 trace로 묶인다.
 * 옛 일괄 수집 API(/api/public/ingestion)는 2026-11-16에 클라우드에서 닫혀 OTLP(JSON)로 보낸다. 점수는 /api/public/scores.
 * 키가 없으면 아무것도 하지 않는다. 서비스(APP) 호출은 capsule.llm.langfuse.app=true일 때만: 실제 사용자 대화가 밖으로 나가므로
 */
@Component
public class LangfuseExporter {

    private static final Logger log = LoggerFactory.getLogger(LangfuseExporter.class);

    // ponytail: 스레드 하나 + 큐 1000, 넘치면 버린다(추적은 잃어도 서비스엔 영향 없음). 호출이 많아지면 span을 묶어 보낸다
    private final ThreadPoolExecutor sender = new ThreadPoolExecutor(
            1,
            1,
            0,
            TimeUnit.SECONDS,
            new ArrayBlockingQueue<>(1000),
            r -> {
                Thread t = new Thread(r, "langfuse");
                t.setDaemon(true);
                return t;
            },
            new ThreadPoolExecutor.DiscardPolicy());
    private final HttpClient http =
            HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
    private final String host;
    private final String auth;
    private final boolean app;
    private final String environment;

    public LangfuseExporter(
            @Value("${capsule.llm.langfuse.host:https://cloud.langfuse.com}") String host,
            @Value("${capsule.llm.langfuse.public-key:}") String publicKey,
            @Value("${capsule.llm.langfuse.secret-key:}") String secretKey,
            @Value("${capsule.llm.langfuse.app:false}") boolean app,
            @Value("${capsule.llm.langfuse.environment:local}") String environment) {
        this.host = host.replaceAll("/+$", "");
        this.auth = publicKey.isBlank() || secretKey.isBlank()
                ? null
                : "Basic "
                        + Base64.getEncoder()
                                .encodeToString((publicKey + ":" + secretKey).getBytes(StandardCharsets.UTF_8));
        this.app = app;
        this.environment = environment;
    }

    /** 이 꼬리표의 호출을 보내는지 */
    public boolean enabled(String source) {
        return auth != null && (app || !LlmContext.APP.equals(source));
    }

    /** LLM 호출 한 번. input · output이 null이면 내용 없이 숫자만 (llm_usages의 log-content 규칙을 따른다) */
    public void generation(
            LlmContext ctx,
            String purpose,
            String provider,
            String model,
            String input,
            String output,
            Llm.Usage u,
            double cost,
            Instant start,
            Instant end,
            Long ttftMs,
            String error) {
        if (!enabled(ctx.source())) return;
        Map<String, Object> a =
                trace(ctx.source(), ctx.userId(), ctx.sessionId() == null ? null : "연결 " + ctx.sessionId());
        a.put("langfuse.trace.name", purpose);
        a.put("langfuse.observation.type", "generation");
        a.put("langfuse.observation.model.name", model);
        a.put("langfuse.observation.metadata.provider", provider);
        if (ctx.promptVersionIds() != null && !ctx.promptVersionIds().isEmpty())
            a.put(
                    "langfuse.observation.metadata.prompt_versions",
                    ctx.promptVersionIds().toString());
        a.put("langfuse.observation.input", input);
        a.put("langfuse.observation.output", output);
        a.put(
                "langfuse.observation.usage_details",
                LlmJson.write(Map.of(
                        "input", u.input(),
                        "output", u.output(),
                        "cache_read_input_tokens", u.cacheRead(),
                        "cache_creation_input_tokens", u.cacheWrite())));
        a.put("langfuse.observation.cost_details", LlmJson.write(Map.of("total", cost)));
        if (ttftMs != null)
            a.put(
                    "langfuse.observation.completion_start_time",
                    start.plusMillis(ttftMs).toString());
        if (error != null) {
            a.put("langfuse.observation.level", "ERROR");
            a.put("langfuse.observation.status_message", error);
        }
        post("/api/public/otel/v1/traces", spans(ctx.traceId(), purpose, start, end, a));
    }

    /**
     * 평가 대본 하나가 끝났을 때: 그 trace에 대본 전체(입력 · 출력)와 이름을 붙이고, 심사 점수를 단다.
     * 실행 하나 = Langfuse 세션 하나라서, 세션끼리 놓고 고치기 전 · 후를 비교한다
     */
    public void evalResult(
            UUID traceId,
            String caseName,
            String run,
            String turns,
            String transcript,
            BigDecimal judge,
            String judgeNote,
            String error,
            Instant start,
            Instant end) {
        if (!enabled(LlmContext.EVAL)) return;
        Map<String, Object> a = trace(LlmContext.EVAL, null, run);
        a.put("langfuse.trace.name", caseName);
        a.put("langfuse.observation.type", "span");
        a.put("langfuse.observation.input", turns);
        a.put("langfuse.observation.output", transcript);
        if (error != null) {
            a.put("langfuse.observation.level", "ERROR");
            a.put("langfuse.observation.status_message", error);
        }
        post("/api/public/otel/v1/traces", spans(traceId, caseName, start, end, a));
        if (judge != null)
            post(
                    "/api/public/scores",
                    LlmJson.write(List.of(scoreBody(traceId, "심사", judge.doubleValue(), judgeNote))));
    }

    /** 코드가 매긴 점수 하나 (품질 테스트의 통과 여부 등). 같은 trace · 이름이면 같은 id라 다시 보내도 하나로 남는다(같은 날 안) */
    public void score(UUID traceId, String name, double value, String comment) {
        if (!enabled(LlmContext.EVAL)) return;
        Map<String, Object> s = scoreBody(traceId, name, value, comment);
        s.put("id", hex(traceId) + "-" + Integer.toHexString(name.hashCode()));
        post("/api/public/scores", LlmJson.write(List.of(s)));
    }

    private Map<String, Object> trace(String source, Long userId, String session) {
        Map<String, Object> a = new LinkedHashMap<>();
        // trace 속성은 span마다 붙여야 Langfuse에서 걸러 볼 수 있다
        a.put("langfuse.environment", environment);
        a.put("langfuse.trace.metadata.source", source);
        if (userId != null) a.put("langfuse.user.id", String.valueOf(userId));
        if (session != null) a.put("langfuse.session.id", session);
        return a;
    }

    private static Map<String, Object> scoreBody(UUID traceId, String name, double value, String comment) {
        Map<String, Object> s = new LinkedHashMap<>();
        s.put("traceId", hex(traceId));
        s.put("name", name);
        s.put("value", value);
        s.put("dataType", "NUMERIC");
        if (comment != null) s.put("comment", comment.length() > 2000 ? comment.substring(0, 2000) : comment);
        return s;
    }

    /** OTLP/JSON: span 하나. 부모 없이 traceId로만 묶는다 (값이 null인 속성은 뺀다) */
    static String spans(UUID traceId, String name, Instant start, Instant end, Map<String, Object> attributes) {
        List<Map<String, Object>> attrs = new ArrayList<>();
        attributes.forEach((k, v) -> {
            if (v == null) return;
            Map<String, Object> value = v instanceof Boolean b
                    ? Map.of("boolValue", b)
                    : v instanceof Number n && !(v instanceof Double)
                            ? Map.of("intValue", String.valueOf(n))
                            : v instanceof Double d ? Map.of("doubleValue", d) : Map.of("stringValue", v.toString());
            attrs.add(Map.of("key", k, "value", value));
        });
        Map<String, Object> span = new LinkedHashMap<>();
        span.put("traceId", hex(traceId));
        span.put("spanId", String.format("%016x", ThreadLocalRandom.current().nextLong()));
        span.put("name", name);
        span.put("kind", 1);
        span.put("startTimeUnixNano", nanos(start));
        span.put("endTimeUnixNano", nanos(end));
        span.put("attributes", attrs);
        return LlmJson.write(Map.of(
                "resourceSpans",
                List.of(Map.of(
                        "resource",
                        Map.of(
                                "attributes",
                                List.of(Map.of("key", "service.name", "value", Map.of("stringValue", "capsule")))),
                        "scopeSpans",
                        List.of(Map.of("scope", Map.of("name", "capsule.llm"), "spans", List.of(span)))))));
    }

    static String hex(UUID id) {
        return id.toString().replace("-", "");
    }

    private static String nanos(Instant t) {
        return String.valueOf(t.getEpochSecond() * 1_000_000_000L + t.getNano());
    }

    private void post(String path, String body) {
        sender.execute(() -> {
            try {
                HttpResponse<String> r = http.send(
                        HttpRequest.newBuilder(URI.create(host + path))
                                .timeout(Duration.ofSeconds(10))
                                .header("Authorization", auth)
                                .header("Content-Type", "application/json")
                                .header("x-langfuse-ingestion-version", "4")
                                .POST(HttpRequest.BodyPublishers.ofString(body))
                                .build(),
                        HttpResponse.BodyHandlers.ofString());
                if (r.statusCode() >= 300 || r.statusCode() == 207)
                    log.warn("Langfuse {} {}: {}", path, r.statusCode(), r.body());
            } catch (Exception e) {
                if (e instanceof InterruptedException) Thread.currentThread().interrupt();
                log.warn("Langfuse 전송 실패 {} (호출 결과는 그대로 씀): {}", path, e.toString());
            }
        });
    }
}
