package com.capsule.credit.domain;

import com.capsule.common.error.ErrorCode;
import org.springframework.http.HttpStatus;

/** credit 모듈 에러 코드 (api.md 53) */
public enum CreditErrorCode implements ErrorCode {
    /** 53: 오늘(오전 5시 기준) 이미 받음 */
    ALREADY_CHECKED_IN(HttpStatus.CONFLICT),
    /** 53: 14칸을 다 채움 */
    ATTENDANCE_COMPLETED(HttpStatus.CONFLICT);

    private final HttpStatus status;

    CreditErrorCode(HttpStatus status) {
        this.status = status;
    }

    @Override
    public HttpStatus status() {
        return status;
    }

    @Override
    public String code() {
        return name();
    }
}
