package com.capsule.dialogue.api;

import java.time.Instant;

/** 대화에서 일어난 일 (운영 신호 ops가 받는다, analytics.md). 대화 원문은 담지 않는다 */
public final class DialogueEvents {

    private DialogueEvents() {}

    /**
     * 답장을 저장함 (20 · 28).
     *
     * @param charged 이번에 깎인 크레딧 (보이스 20 · 고급 30)
     * @param latencyMs 요청을 받고 답을 저장할 때까지
     */
    public record MessageAnswered(
            long userId,
            long connectionId,
            long mateId,
            String mode,
            String inputType,
            boolean voice,
            boolean fallback,
            boolean safetyWarning,
            int charged,
            String pipelineVersion,
            int replyChars,
            int lineCount,
            long latencyMs,
            Instant at) {}

    /**
     * 메이트가 먼저 한 말 (19 반응 · 말 걸기).
     *
     * @param llm LLM이 쓴 말이면 true, 미리 쓴 대사면 false
     */
    public record MateSpoke(
            long userId,
            long connectionId,
            long mateId,
            String trigger,
            Integer intensity,
            boolean llm,
            String pipelineVersion,
            Instant at) {}

    /** 답장 신고 (41) */
    public record MessageReported(long userId, long mateId, long messageId, String category, Instant at) {}

    /** 메시지 지우기 (55) */
    public record MessageDeleted(long userId, long mateId, Instant at) {}

    /** 안전 위반 턴 (20 '안전') */
    public record SafetyFlagged(long userId, long connectionId, String category, Instant at) {}

    /** LLM 호출 한 번 (비용 · 실패 셈). 용도는 CHAT · REACTION · MEMORY · DECIDE · SUMMARY … */
    public record LlmCalled(
            String purpose, String model, double costUsd, boolean failed, String provider, String error) {

        public LlmCalled(String purpose, String model, double costUsd, boolean failed) {
            this(purpose, model, costUsd, failed, null, null);
        }
    }

    /**
     * 서버가 뜬 뒤 공급자 점검 결과 한 줄씩 (ADR 0060). 예: "✅ LLM anthropic (기본)", "❌ LLM openai (대체): openai HTTP 401"
     */
    public record ProvidersChecked(java.util.List<String> lines) {}

    /** 음성 한 조각을 못 만듦 (공급자 오류 · 동시 요청 자리 없음) */
    public record VoiceFailed(String provider, String reason) {}

    /** 기억 정리 자리를 못 얻어 이번 턴을 건너뜀 */
    public record MemorySkipped(long userId) {}

    /** 음성이 끝까지 못 나간 턴의 보이스 몫을 돌려줌 (28 '음성') */
    public record VoiceRefunded(long userId, int amount, Instant at) {}

    /** 기본 모드 하루 상한에 닿음 (20 '하루 상한') */
    public record ChatLimitReached(long userId, int limit, Instant at) {}

    /**
     * 응답 상태(200)를 이미 보낸 뒤 서버에서 실패: 28 스트림 도중 오류 · 보이스 환불 실패. 5xx로 세지 않는 서버 오류라 따로 알린다
     *
     * @param where "stream" · "refund"
     * @param error 실패 원인 (운영 알림은 종류 · 코드 위치만 쓰고 메시지는 보내지 않는다)
     */
    public record ReplyFailed(String where, Throwable error) {}
}
