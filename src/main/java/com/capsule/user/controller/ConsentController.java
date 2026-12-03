package com.capsule.user.controller;

import com.capsule.common.config.ApiTags;
import com.capsule.common.response.ApiResponse;
import com.capsule.common.security.LoginUser;
import com.capsule.user.dto.Consent;
import com.capsule.user.dto.ConsentRequest;
import com.capsule.user.dto.ConsentsResponse;
import com.capsule.user.service.ConsentService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** api.md 56, 57 (계정 설정 「약관」 탭, 2026-12-01) */
@RestController
@RequestMapping("/api/me/consents")
@Tag(name = ApiTags.ONBOARDING_HOME)
@RequiredArgsConstructor
public class ConsentController {

    private final ConsentService consents;

    @Operation(
            summary = "56. 약관 동의 내역",
            description = "지금 시행 중인 약관마다 동의 여부 · 동의한 버전 · 동의일/철회일. 상태는 그 약관의 마지막 동의 기록 (명세: api.md 56)")
    @GetMapping
    public ApiResponse<ConsentsResponse> list(@LoginUser long userId) {
        return ApiResponse.ok(consents.list(userId));
    }

    @Operation(
            summary = "57. 선택 약관 동의 · 철회",
            description = "동의는 그 약관의 최신 버전으로만, 필수 약관 철회는 400. 지금 상태와 같으면 기록을 더하지 않음 (명세: api.md 57)")
    @PutMapping("/{code}")
    public ApiResponse<Consent> update(
            @LoginUser long userId, @PathVariable String code, @RequestBody ConsentRequest req) {
        return ApiResponse.ok(consents.update(userId, code, req));
    }
}
