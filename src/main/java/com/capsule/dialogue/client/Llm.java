package com.capsule.dialogue.client;

import java.util.Map;

/** LLM 호출의 공통 타입 (요청 블록 · 결과 · 사용량 · 가격). 호출은 LlmGateway가 한다. */
public final class Llm {
    private Llm() {}

    /** cache=true인 블록에 프롬프트 캐시 지점을 둔다. 바뀌는 내용은 시스템에 넣지 않는다(캐시가 깨짐). */
    public record SystemBlock(String text, boolean cache) {}

    /**
     * cache=true면 이 턴까지의 접두사에 캐시 지점을 하나 더 둔다 (Anthropic). 다음 턴에도 그대로인 지난 대화의 턴에 두면
     * 고정 블록뿐 아니라 히스토리까지 캐시에서 읽는다 (ADR 0047). 지원하지 않는 공급자는 무시한다
     */
    public record ChatTurn(String role, String text, boolean cache) {
        public ChatTurn(String role, String text) {
            this(role, text, false);
        }
    }

    /**
     * 흘러온 글 중 실제로 화면에 나간 게 있는지 아는 스트림 받는 쪽 (28 메시지 스트리밍).
     * 나간 뒤 실패하면 게이트웨이가 다시 부르지 않는다. 숨긴 칸(표정 줄)만 온 때는 대체 공급자로 넘어가도 된다
     */
    public interface TextSink extends java.util.function.Consumer<String> {
        boolean shown();
    }

    public record Usage(int input, int cacheWrite, int cacheRead, int output) {
        public static final Usage ZERO = new Usage(0, 0, 0, 0);

        public int promptTotal() {
            return input + cacheWrite + cacheRead;
        }
    }

    public record Result(
            String text, Usage usage, Long ttftMs, long totalMs, String stopReason, boolean thinkingSeen) {}

    /** 달러/백만 토큰. 캐시 쓰기는 5분 캐시 기준. */
    public record Price(double in, double cacheWrite, double cacheRead, double out) {
        public double cost(Usage u) {
            return (u.input() * in + u.cacheWrite() * cacheWrite + u.cacheRead() * cacheRead + u.output() * out) / 1e6;
        }
    }
    /** Anthropic 공식 가격표(2026-11-01 확인, Sonnet 5.5 캐시 읽기는 2026-11-04 $0.20으로 정정). 설정 파일에서 덮어쓸 수 있게 Spring 쪽에서 주입한다. */
    public static final Map<String, Price> DEFAULT_PRICES = Map.of(
            "claude-haiku-5-5", new Price(0.10, 0.125, 0.01, 0.50),
            "claude-sonnet-5-5", new Price(2, 2.5, 0.20, 10),
            "claude-opus-5-5", new Price(4, 5, 0.20, 20));
}
