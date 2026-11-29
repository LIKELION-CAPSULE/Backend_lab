package com.capsule.credit.controller;

import com.capsule.common.config.ApiTags;
import com.capsule.common.response.ApiResponse;
import com.capsule.common.security.LoginUser;
import com.capsule.credit.dto.AttendanceResponse;
import com.capsule.credit.dto.CheckInResponse;
import com.capsule.credit.dto.CreditSummaryResponse;
import com.capsule.credit.dto.CreditTransactionsResponse;
import com.capsule.credit.service.CreditHistoryService;
import com.capsule.credit.service.CreditService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@Tag(name = ApiTags.CREDIT)
@RequiredArgsConstructor
public class CreditController {

    private final CreditService credits;
    private final CreditHistoryService history;

    @Operation(summary = "33. 내 크레딧", description = "오늘 남은 · 출석분 · 초대분 · 오늘 쓴 양 · 초대 보상 횟수 (명세: api.md 33)")
    @GetMapping("/api/credits")
    public ApiResponse<CreditSummaryResponse> summary(@LoginUser long userId) {
        CreditService.Summary s = credits.summaryWithUsage(userId);
        return ApiResponse.ok(CreditSummaryResponse.of(s.credits(), s.todayUsed(), s.invitedFriends()));
    }

    @Operation(summary = "34. 크레딧 내역", description = "최신순, filter ALL · ATTENDANCE · USE · INVITE, 커서 (명세: api.md 34)")
    @GetMapping("/api/credits/transactions")
    public ApiResponse<CreditTransactionsResponse> transactions(
            @LoginUser long userId,
            @RequestParam(required = false) String filter,
            @RequestParam(required = false) String cursor,
            @RequestParam(required = false) Integer size) {
        return ApiResponse.ok(history.page(userId, filter, cursor, size));
    }

    @Operation(summary = "52. 출석 상태", description = "오늘 받았는지 · 채운 칸 수(0~14) · 하루 지급량 (명세: api.md 52)")
    @GetMapping("/api/attendance")
    public ApiResponse<AttendanceResponse> attendance(@LoginUser long userId) {
        CreditService.Attendance a = credits.attendance(userId);
        return ApiResponse.ok(new AttendanceResponse(
                a.checkedToday(),
                a.cycleDay(),
                a.totalDays(),
                CreditService.ATTENDANCE_DAYS,
                CreditService.ATTENDANCE_AMOUNT));
    }

    @Operation(
            summary = "53. 오늘 출석하기",
            description = "출석분 1,500 지급. 409 ALREADY_CHECKED_IN · ATTENDANCE_COMPLETED (명세: api.md 53)")
    @PostMapping("/api/attendance/check-in")
    @ResponseStatus(HttpStatus.CREATED)
    public ApiResponse<CheckInResponse> checkIn(@LoginUser long userId) {
        CreditService.CheckIn c = credits.checkIn(userId);
        CreditService.Summary s = c.summary();
        return ApiResponse.ok(new CheckInResponse(
                c.granted(), c.cycleDay(), CreditSummaryResponse.of(s.credits(), s.todayUsed(), s.invitedFriends())));
    }
}
