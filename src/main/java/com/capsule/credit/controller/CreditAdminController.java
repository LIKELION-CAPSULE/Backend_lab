package com.capsule.credit.controller;

import com.capsule.common.error.ApiException;
import com.capsule.common.error.CommonErrorCode;
import com.capsule.common.response.ApiResponse;
import com.capsule.credit.api.CreditTypes.Credits;
import com.capsule.credit.dto.BusinessGrantRequest;
import com.capsule.credit.service.CreditService;
import io.swagger.v3.oas.annotations.Hidden;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** 운영 지급 관리용 API (ADR 0049). 토큰은 콘텐츠 관리용 API와 같은 것 (CreditAdminSecurityConfig) */
@Hidden
@Slf4j
@RestController
@RequiredArgsConstructor
@ConditionalOnProperty(name = "capsule.content.admin.token")
public class CreditAdminController {

    private final CreditService credits;

    @PostMapping("/internal/credit/business-grants")
    @ResponseStatus(HttpStatus.CREATED)
    public ApiResponse<Credits> grant(@RequestBody BusinessGrantRequest req) {
        if (req == null || !req.valid()) throw new ApiException(CommonErrorCode.INVALID_REQUEST);
        try {
            Credits after = credits.grantBusiness(
                    req.userId(),
                    req.amount(),
                    req.reason().strip(),
                    req.grantedBy().strip());
            log.info(
                    "운영 지급 user={} amount={} by={} reason={}",
                    req.userId(),
                    req.amount(),
                    req.grantedBy(),
                    req.reason());
            return ApiResponse.ok(after);
        } catch (DataIntegrityViolationException e) {
            log.warn(
                    "운영 지급 실패 user={}: {}",
                    req.userId(),
                    e.getMostSpecificCause().getMessage());
            throw new ApiException(CommonErrorCode.NOT_FOUND); // 없는 사용자 (FK)
        }
    }
}
