package com.capsule.dialogue.domain;

import com.capsule.common.error.ErrorCode;
import org.springframework.http.HttpStatus;

/** dialogue 모듈 에러 코드 (api.md 19, 20, 28, 32, 40, 41 + 실험실) */
public enum DialogueErrorCode implements ErrorCode {
    // 대화 (api.md 19, 20, 28)
    // 2026-11-23 세션 → 연결 (api.md 19 · 20 · 28)
    CONNECTION_NOT_FOUND(HttpStatus.NOT_FOUND),
    CONNECTION_ENDED(HttpStatus.CONFLICT),
    EVENT_NOT_FOUND(HttpStatus.NOT_FOUND),
    CHARACTER_NOT_IN_SESSION(HttpStatus.BAD_REQUEST),
    /** 안전 위반 반복으로 대화 정지 (api.md 20 · 28 '안전', detail.until) */
    CHAT_SUSPENDED(HttpStatus.FORBIDDEN),
    /** 고급 모드인데 크레딧이 모자람 (api.md 20 · 28, detail.credits) */
    CREDIT_INSUFFICIENT(HttpStatus.CONFLICT),
    /** 기본 모드 하루 상한 (api.md 20 '하루 상한', detail.resetAt) */
    DAILY_CHAT_LIMIT(HttpStatus.TOO_MANY_REQUESTS),
    // 대화방 기록 (api.md 32, 2026-11-23)
    MATE_NOT_FOUND(HttpStatus.NOT_FOUND),
    /** 47 대화 초기화: 이 메이트와 연결 중이면 끝낸 뒤에 (2026-11-24) */
    CONNECTION_IN_PROGRESS(HttpStatus.CONFLICT),
    // 에피소드 (api.md 50 · 51, 2026-11-28)
    EPISODE_NOT_FOUND(HttpStatus.NOT_FOUND),
    /** 51: 에피소드가 다 열리기 전에는 고를 수 없다 (E-1) */
    EPISODE_LOCKED(HttpStatus.CONFLICT),
    // 답변 평가 · 신고 (api.md 40 · 41, 2026-11-23)
    MESSAGE_NOT_FOUND(HttpStatus.NOT_FOUND),
    ALREADY_REPORTED(HttpStatus.CONFLICT),
    // 실험실 (/internal/llm-lab)
    LOGIN_FAILED(HttpStatus.UNAUTHORIZED),
    CHARACTER_NOT_FOUND(HttpStatus.NOT_FOUND),
    CHARACTER_REQUIRED(HttpStatus.BAD_REQUEST),
    CHARACTER_ID_MISMATCH(HttpStatus.BAD_REQUEST),
    CONTENT_NOT_FOUND(HttpStatus.NOT_FOUND),
    SETTING_NOT_FOUND(HttpStatus.NOT_FOUND),
    SETTINGS_READ_ONLY(HttpStatus.FORBIDDEN),
    UNKNOWN_PROMPT_KEY(HttpStatus.BAD_REQUEST),
    UNKNOWN_KIND(HttpStatus.BAD_REQUEST),
    UNKNOWN_PIPELINE(HttpStatus.BAD_REQUEST),
    EMPTY_PROMPT(HttpStatus.BAD_REQUEST),
    INVALID_YAML(HttpStatus.BAD_REQUEST),
    PROMPT_VERSION_NOT_FOUND(HttpStatus.NOT_FOUND),
    /** 고정(pin)한 버전이 없거나 다른 키 → 요청이 틀린 것이라 400 (코드는 위와 같음) */
    PINNED_PROMPT_VERSION_NOT_FOUND(HttpStatus.BAD_REQUEST, "PROMPT_VERSION_NOT_FOUND"),
    LAB_SESSION_NOT_FOUND(HttpStatus.NOT_FOUND),
    LAB_TURN_NOT_FOUND(HttpStatus.NOT_FOUND),
    EVAL_CASE_NOT_FOUND(HttpStatus.NOT_FOUND),
    EVAL_RUN_NOT_FOUND(HttpStatus.NOT_FOUND),
    EVAL_RESULT_NOT_FOUND(HttpStatus.NOT_FOUND);

    private final HttpStatus status;
    private final String code;

    DialogueErrorCode(HttpStatus status) {
        this(status, null);
    }

    DialogueErrorCode(HttpStatus status, String code) {
        this.status = status;
        this.code = code;
    }

    @Override
    public HttpStatus status() {
        return status;
    }

    @Override
    public String code() {
        return code != null ? code : name();
    }
}
