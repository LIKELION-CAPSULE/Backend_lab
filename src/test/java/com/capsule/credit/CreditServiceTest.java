package com.capsule.credit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.capsule.TestcontainersConfiguration;
import com.capsule.common.error.ApiException;
import com.capsule.credit.api.CreditCommands;
import com.capsule.credit.api.CreditQuery;
import com.capsule.credit.api.CreditTypes.Credits;
import com.capsule.credit.api.CreditTypes.SpendResult;
import com.capsule.credit.domain.CreditErrorCode;
import com.capsule.credit.service.CreditService;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

/** 크레딧 규칙 (api.md 33, ADR 0031): 출석 1,500 · 받은 다음 날 오전 5시 소멸 · 하루는 0시, 초대분 소멸 없음, 출석분부터 사용, 요청 한 번만 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
class CreditServiceTest {

    @Autowired
    CreditQuery query;

    @Autowired
    CreditCommands commands;

    @Autowired
    CreditService credits;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    MockMvc mvc;

    long userId;

    @BeforeEach
    void newUser() {
        userId = jdbc.queryForObject(
                "INSERT INTO users (nickname, email, password) VALUES ('테스트', ?, 'x') RETURNING id",
                Long.class,
                "credit-" + UUID.randomUUID() + "@test.invalid");
    }

    @Test
    void aVoiceRefundIsGrantedOnceAndNeverExpires() {
        // 음성이 끝까지 못 나간 턴의 보이스 몫 (api.md 28 '음성', 34 REFUND)
        assertThat(commands.refund(userId, 20, "보이스 환불 · 채린", "voice:abc")).isTrue();
        assertThat(commands.refund(userId, 20, "보이스 환불 · 채린", "voice:abc")).isFalse(); // 같은 요청은 한 번
        assertThat(query.current(userId).todayRemaining()).isEqualTo(20);
        assertThat(jdbc.queryForObject(
                        "SELECT type || ':' || change FROM credit_ledger WHERE user_id = ? ORDER BY id DESC LIMIT 1",
                        String.class,
                        userId))
                .isEqualTo("REFUND:20");
    }

    @Test
    void attendanceIsGrantedOnlyByTheButtonOncePerDay() {
        assertThat(query.current(userId).todayRemaining()).isZero(); // 조회는 출석분을 주지 않는다 (2026-11-29)
        assertThat(credits.attendance(userId)).isEqualTo(new CreditService.Attendance(false, 0));

        CreditService.CheckIn in = credits.checkIn(userId);
        assertThat(in.granted()).isEqualTo(1500);
        assertThat(in.cycleDay()).isEqualTo(1);
        Credits first = in.summary().credits();
        assertThat(first.todayRemaining()).isEqualTo(1500);
        assertThat(first.attendanceRemaining()).isEqualTo(1500);
        assertThat(first.low()).isFalse();
        assertThat(first.attendanceExpiresAt()).isAfter(java.time.Instant.now());
        assertThat(first.attendanceGrantedNow()).isTrue(); // 방금 지급 → 출석 토스트
        assertThat(query.current(userId).attendanceGrantedNow()).isFalse();
        assertThat(credits.attendance(userId)).isEqualTo(new CreditService.Attendance(true, 1));

        assertThatThrownBy(() -> credits.checkIn(userId))
                .isInstanceOfSatisfying(
                        ApiException.class,
                        e -> assertThat(e.errorCode()).isEqualTo(CreditErrorCode.ALREADY_CHECKED_IN));
        assertThat(types()).containsExactly("ATTENDANCE");
    }

    @Test
    void twoTabsAtOnceGrantOnce() throws Exception {
        try (ExecutorService pool = Executors.newFixedThreadPool(2)) {
            Callable<Boolean> tap = () -> {
                try {
                    credits.checkIn(userId);
                    return true;
                } catch (ApiException e) {
                    return false;
                }
            };
            List<Future<Boolean>> both = pool.invokeAll(List.of(tap, tap));
            assertThat(both.get(0).get() ^ both.get(1).get()).isTrue(); // 하나만 성공
        }
        assertThat(types()).containsExactly("ATTENDANCE");
    }

    @Test
    void daysAccumulateWithGapsAndStopAtFourteen() {
        // 지난 13일 중 띄엄띄엄 출석 (빠진 날이 있어도 처음부터 다시 하지 않는다)
        for (int i = 1; i <= 13; i++) {
            jdbc.update(
                    "INSERT INTO credit_grants (user_id, kind, amount, remaining, granted_on, expires_at, expired_at)"
                            + " VALUES (?, 'ATTENDANCE', 1500, 0, current_date - ?, now(), now())",
                    userId,
                    i * 2);
        }
        assertThat(credits.attendance(userId).cycleDay()).isEqualTo(13);
        assertThat(credits.checkIn(userId).cycleDay()).isEqualTo(14);
        // 다음 날: 14칸을 다 채워서 더 주지 않는다
        jdbc.update("UPDATE credit_grants SET granted_on = granted_on - 1 WHERE user_id = ?", userId);
        assertThatThrownBy(() -> credits.checkIn(userId))
                .isInstanceOfSatisfying(
                        ApiException.class,
                        e -> assertThat(e.errorCode()).isEqualTo(CreditErrorCode.ATTENDANCE_COMPLETED));
        assertThat(credits.attendance(userId)).isEqualTo(new CreditService.Attendance(false, 14));
    }

    @Test
    void yesterdaysAttendanceExpiresAndTodaysIsGranted() {
        credits.checkIn(userId);
        commands.spend(userId, 20, "보이스 대화 · 채린", UUID.randomUUID());
        // 어제 받은 것으로 만든다 (오늘 오전 5시가 지나 사라짐)
        jdbc.update(
                "UPDATE credit_grants SET granted_on = granted_on - 1, expires_at = now() - interval '1 second'"
                        + " WHERE user_id = ?",
                userId);
        Credits now = credits.checkIn(userId).summary().credits();
        assertThat(now.todayRemaining()).isEqualTo(1500);
        assertThat(types()).containsExactly("ATTENDANCE", "USE", "EXPIRE", "ATTENDANCE");
        assertThat(jdbc.queryForList(
                        "SELECT change FROM credit_ledger WHERE user_id = ? ORDER BY id", Integer.class, userId))
                .containsExactly(1500, -20, -1480, 1500);
        assertThat(jdbc.queryForList(
                        "SELECT balance_after FROM credit_ledger WHERE user_id = ? ORDER BY id", Integer.class, userId))
                .containsExactly(1500, 1480, 0, 1500);
    }

    @Test
    void spendUsesAttendanceFirstOnceAndNeverGoesNegative() {
        credits.checkIn(userId);
        assertThat(commands.grantInvite(userId, 1000, 1L, true, "친구 초대")).isTrue();
        assertThat(commands.grantInvite(userId, 1000, 1L, true, "친구 초대")).isFalse(); // 한 번만

        UUID request = UUID.randomUUID();
        SpendResult spent = commands.spend(userId, 1600, "고급 대화 · 채린", request);
        assertThat(spent.spent()).isTrue();
        assertThat(spent.credits().attendanceRemaining()).isZero(); // 사라지는 출석분부터
        assertThat(spent.credits().inviteBalance()).isEqualTo(900);
        assertThat(commands.spend(userId, 1600, "고급 대화 · 채린", request).credits().todayRemaining())
                .isEqualTo(900); // 같은 요청은 한 번만

        SpendResult tooMuch = commands.spend(userId, 901, "고급 대화 · 채린", UUID.randomUUID());
        assertThat(tooMuch.spent()).isFalse();
        assertThat(tooMuch.credits().todayRemaining()).isEqualTo(900);

        commands.spend(userId, 850, "고급 대화 · 채린", UUID.randomUUID());
        Credits low = query.current(userId);
        assertThat(low.low()).isTrue();
        assertThat(low.exhausted()).isFalse();
        commands.spend(userId, 50, "보이스 대화 · 채린", UUID.randomUUID());
        assertThat(query.current(userId).exhausted()).isTrue();
    }

    @Test
    void summaryAndTransactionsApi() throws Exception {
        String sub = String.valueOf(userId);
        mvc.perform(get("/api/attendance").with(jwt().jwt(j -> j.subject(sub))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.checkedToday").value(false))
                .andExpect(jsonPath("$.data.cycleDay").value(0))
                .andExpect(jsonPath("$.data.totalDays").value(0))
                .andExpect(jsonPath("$.data.cycleLength").value(14))
                .andExpect(jsonPath("$.data.rewardPerDay").value(1500));
        mvc.perform(post("/api/attendance/check-in").with(jwt().jwt(j -> j.subject(sub))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.granted").value(1500))
                .andExpect(jsonPath("$.data.cycleDay").value(1))
                .andExpect(jsonPath("$.data.credits.todayRemaining").value(1500))
                .andExpect(jsonPath("$.data.credits.attendanceGrantedNow").value(true))
                .andExpect(jsonPath("$.data.credits.todayUsed").value(0));
        mvc.perform(post("/api/attendance/check-in").with(jwt().jwt(j -> j.subject(sub))))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ALREADY_CHECKED_IN"));
        commands.grantInvite(userId, 1000, 2L, false, "친구 초대"); // 받은 사람 몫: 친구를 초대한 건 아님
        commands.spend(userId, 50, "보이스 · 고급 대화 · 채린", UUID.randomUUID());

        mvc.perform(get("/api/credits").with(jwt().jwt(j -> j.subject(sub))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.todayRemaining").value(2450))
                .andExpect(jsonPath("$.data.attendanceRemaining").value(1450))
                .andExpect(jsonPath("$.data.inviteBalance").value(1000))
                .andExpect(jsonPath("$.data.todayUsed").value(50))
                .andExpect(jsonPath("$.data.invitedFriends").value(0))
                .andExpect(jsonPath("$.data.attendanceExpiresAt").isString());

        // 최신순: 사용 → 초대 → 출석
        String first = mvc.perform(
                        get("/api/credits/transactions").param("size", "2").with(jwt().jwt(j -> j.subject(sub))))
                .andExpect(jsonPath("$.data.items.length()").value(2))
                .andExpect(jsonPath("$.data.items[0].type").value("USE"))
                .andExpect(jsonPath("$.data.items[0].change").value(-50))
                .andExpect(jsonPath("$.data.items[0].balanceAfter").value(2450))
                .andExpect(jsonPath("$.data.items[1].type").value("INVITE"))
                .andReturn()
                .getResponse()
                .getContentAsString();
        String cursor = com.jayway.jsonpath.JsonPath.read(first, "$.data.nextCursor");
        mvc.perform(get("/api/credits/transactions")
                        .param("size", "2")
                        .param("cursor", cursor)
                        .with(jwt().jwt(j -> j.subject(sub))))
                .andExpect(jsonPath("$.data.items.length()").value(1))
                .andExpect(jsonPath("$.data.items[0].type").value("ATTENDANCE"))
                .andExpect(jsonPath("$.data.nextCursor").value(org.hamcrest.Matchers.nullValue()));
        mvc.perform(get("/api/credits/transactions").param("filter", "USE").with(jwt().jwt(j -> j.subject(sub))))
                .andExpect(jsonPath("$.data.items.length()").value(1));
        mvc.perform(get("/api/credits/transactions").param("filter", "NOPE").with(jwt().jwt(j -> j.subject(sub))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
        mvc.perform(get("/api/credits")).andExpect(status().isUnauthorized());
    }

    @Test
    void invitedFriendsCountsOnlyInviterRewards() throws Exception {
        commands.grantInvite(userId, 1000, 7L, false, "친구 초대");
        commands.grantInvite(userId, 1000, 8L, true, "친구 초대");
        commands.grantInvite(userId, 1000, 9L, true, "친구 초대");
        String sub = String.valueOf(userId);
        mvc.perform(get("/api/credits").with(jwt().jwt(j -> j.subject(sub))))
                .andExpect(jsonPath("$.data.inviteBalance").value(3000))
                .andExpect(jsonPath("$.data.invitedFriends").value(2));
    }

    /** 하루는 0시(KST) = 15:00Z에 바뀐다. 출석분은 받은 다음 날 오전 5시(KST) = 20:00Z에 사라진다 (api.md 16 · 33, 2026-12-01) */
    @Test
    void dayChangesAtMidnightKstButAttendanceLastsUntilFiveAm() {
        assertThat(com.capsule.common.time.KstDay.dayOf(Instant.parse("2026-11-30T14:59:59Z")))
                .isEqualTo(LocalDate.of(2026, 11, 30));
        assertThat(com.capsule.common.time.KstDay.dayOf(Instant.parse("2026-11-30T15:00:00Z")))
                .isEqualTo(LocalDate.of(2026, 12, 1));
        assertThat(com.capsule.common.time.KstDay.dayOf(Instant.parse("2026-11-30T20:00:00Z")))
                .isEqualTo(LocalDate.of(2026, 12, 1));
        // 12/1에 받은 출석분 → 12/2 오전 5시 KST
        assertThat(CreditService.attendanceExpiry(LocalDate.of(2026, 12, 1)))
                .isEqualTo(Instant.parse("2026-12-01T20:00:00Z"));
    }

    /**
     * 0시 ~ 오전 5시: 어제 출석분이 아직 남아 있는데 오늘 출석을 받을 수 있다. 둘이 같이 있고, 먼저 사라지는 어제 것부터 쓴다.
     * attendanceExpiresAt은 남은 것 중 가장 먼저 사라지는 시각
     */
    @Test
    void betweenMidnightAndFiveAmYesterdaysAttendanceStaysAndTodaysCanBeTaken() {
        credits.checkIn(userId);
        commands.spend(userId, 500, "고급 모드 · 채린", UUID.randomUUID()); // 어제 것 1,000 남음
        // 어제 받은 것으로 만든다: 아직 안 사라짐 (오전 5시까지 1시간 남은 새벽)
        jdbc.update(
                "UPDATE credit_grants SET granted_on = granted_on - 1, expires_at = now() + interval '1 hour'"
                        + " WHERE user_id = ?",
                userId);
        Instant yesterdaysExpiry =
                jdbc.queryForObject("SELECT expires_at FROM credit_grants WHERE user_id = ?", Instant.class, userId);

        Credits both = credits.checkIn(userId).summary().credits(); // 오늘 출석: 409가 아님
        assertThat(both.attendanceRemaining()).isEqualTo(2500);
        assertThat(both.attendanceExpiresAt()).isEqualTo(yesterdaysExpiry);

        Credits after =
                commands.spend(userId, 1200, "고급 모드 · 채린", UUID.randomUUID()).credits();
        assertThat(after.attendanceRemaining()).isEqualTo(1300);
        assertThat(jdbc.queryForList(
                        "SELECT remaining FROM credit_grants WHERE user_id = ? ORDER BY id", Integer.class, userId))
                .containsExactly(0, 1300); // 어제 것(먼저 사라짐)부터 다 쓰고 오늘 것에서 200
        // 어제 것을 다 써서, 이제 가장 먼저 사라지는 남은 출석분은 오늘 것
        assertThat(after.attendanceExpiresAt())
                .isEqualTo(CreditService.attendanceExpiry(com.capsule.common.time.KstDay.dayOf(Instant.now())));
    }

    @Test
    void contractRejectsMissingInputs() {
        assertThatThrownBy(() -> commands.spend(userId, 20, "보이스", null)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> commands.spend(userId, 20, null, UUID.randomUUID()))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> commands.grantInvite(userId, 0, 1L, true, "친구 초대"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    private List<String> types() {
        return jdbc.queryForList("SELECT type FROM credit_ledger WHERE user_id = ? ORDER BY id", String.class, userId);
    }
}
