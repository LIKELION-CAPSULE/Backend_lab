package com.capsule.credit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.capsule.TestcontainersConfiguration;
import com.capsule.credit.api.CreditCommands;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

/** 운영 지급 (ADR 0049): 토큰, 지급 · 기록 · 내역, 사라지지 않음, 없는 사용자 */
@SpringBootTest(properties = "capsule.content.admin.token=content-secret")
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
class CreditAdminApiTest {

    static final String TOKEN = "Bearer content-secret";

    @Autowired
    MockMvc mvc;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    CreditCommands commands;

    long userId;

    @BeforeEach
    void newUser() {
        userId = jdbc.queryForObject(
                "INSERT INTO users (nickname, email, password) VALUES ('최영환', ?, 'x') RETURNING id",
                Long.class,
                "credit-admin-" + UUID.randomUUID() + "@test.invalid");
    }

    private ResultActions grant(String body, String auth) throws Exception {
        var req = post("/internal/credit/business-grants")
                .contentType(MediaType.APPLICATION_JSON)
                .content(body);
        if (auth != null) req.header("Authorization", auth);
        return mvc.perform(req);
    }

    private String body(long user, int amount) {
        return """
                {"userId": %d, "amount": %d, "reason": "팀 QA", "grantedBy": "승희"}""".formatted(user, amount);
    }

    @Test
    void needsTheToken() throws Exception {
        grant(body(userId, 100), null).andExpect(status().isUnauthorized());
        grant(body(userId, 100), "Bearer wrong").andExpect(status().isUnauthorized());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM credit_grants WHERE user_id = ?", Integer.class, userId))
                .isZero();
    }

    @Test
    void grantsRecordsAndShowsInHistory() throws Exception {
        grant(body(userId, 30000), TOKEN)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.todayRemaining").value(30000))
                .andExpect(jsonPath("$.data.businessBalance").value(30000))
                .andExpect(jsonPath("$.data.inviteBalance").value(0));

        var row = jdbc.queryForMap(
                "SELECT b.amount, b.reason, b.granted_by, g.kind, g.expires_at FROM credit_business_grants b"
                        + " JOIN credit_grants g ON g.id = b.grant_id WHERE b.user_id = ?",
                userId);
        assertThat(row).containsEntry("amount", 30000).containsEntry("reason", "팀 QA");
        assertThat(row).containsEntry("granted_by", "승희").containsEntry("kind", "BUSINESS");
        assertThat(row.get("expires_at")).isNull(); // 사라지지 않음

        // 쓰면 줄고, 내역(ALL)에 "캡슐 지급"으로 보인다
        assertThat(commands.spend(userId, 50, "고급 모드 · 보이스 대화 · 채린", UUID.randomUUID())
                        .spent())
                .isTrue();
        mvc.perform(get("/api/credits").with(jwt().jwt(j -> j.subject(String.valueOf(userId)))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.todayRemaining").value(29950))
                .andExpect(jsonPath("$.data.businessBalance").value(29950));
        mvc.perform(get("/api/credits/transactions").with(jwt().jwt(j -> j.subject(String.valueOf(userId)))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items[1].type").value("BUSINESS"))
                .andExpect(jsonPath("$.data.items[1].title").value("캡슐 지급"))
                .andExpect(jsonPath("$.data.items[1].change").value(30000));
    }

    @Test
    void rejectsBadRequestsAndUnknownUsers() throws Exception {
        grant(body(userId, 0), TOKEN).andExpect(status().isBadRequest());
        grant("{\"userId\": %d, \"amount\": 10}".formatted(userId), TOKEN).andExpect(status().isBadRequest());
        grant(body(Long.MAX_VALUE, 100), TOKEN).andExpect(status().isNotFound());
    }
}
