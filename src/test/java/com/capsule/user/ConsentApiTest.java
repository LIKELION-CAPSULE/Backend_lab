package com.capsule.user;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.hamcrest.Matchers.endsWith;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;

/** api.md 56 · 57. 시드 약관 버전 id: 1 SERVICE · 2 PRIVACY · 3 PRIVACY_COLLECTION(필수) · 4 MARKETING(선택) */
class ConsentApiTest extends UserApiTestSupport {

    @Autowired
    JdbcTemplate jdbc;

    @Test
    void listShowsEveryCurrentTermInDisplayOrder() throws Exception {
        MvcResult user = signedUp(uniqueEmail()); // 필수 [1,2,3] 동의

        mvc.perform(get("/api/me/consents").header(HttpHeaders.AUTHORIZATION, bearer(user)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.consents.length()").value(4))
                .andExpect(jsonPath("$.data.consents[0].code").value("SERVICE"))
                .andExpect(jsonPath("$.data.consents[0].name").value("서비스 이용약관"))
                .andExpect(jsonPath("$.data.consents[0].required").value(true))
                .andExpect(jsonPath("$.data.consents[0].termVersionId").value(1))
                .andExpect(jsonPath("$.data.consents[0].latestTermVersionId").value(1))
                .andExpect(jsonPath("$.data.consents[0].agreed").value(true))
                .andExpect(jsonPath("$.data.consents[0].agreedAt").value(endsWith("Z")))
                .andExpect(jsonPath("$.data.consents[0].withdrawnAt").value(nullValue()))
                .andExpect(jsonPath("$.data.consents[1].code").value("PRIVACY"))
                .andExpect(jsonPath("$.data.consents[2].code").value("PRIVACY_COLLECTION"))
                .andExpect(jsonPath("$.data.consents[2].agreed").value(true))
                // 동의한 적 없는 선택 약관
                .andExpect(jsonPath("$.data.consents[3].code").value("MARKETING"))
                .andExpect(jsonPath("$.data.consents[3].required").value(false))
                .andExpect(jsonPath("$.data.consents[3].termVersionId").value(nullValue()))
                .andExpect(jsonPath("$.data.consents[3].latestTermVersionId").value(4))
                .andExpect(jsonPath("$.data.consents[3].agreed").value(false))
                .andExpect(jsonPath("$.data.consents[3].agreedAt").value(nullValue()))
                .andExpect(jsonPath("$.data.consents[3].withdrawnAt").value(nullValue()));
    }

    @Test
    void marketingAgreeWithdrawAgainAppendsRowsAndSameStateAddsNothing() throws Exception {
        MvcResult user = signedUp(uniqueEmail());
        int userId = read(user, "$.data.userId");

        // 동의한 적 없는데 철회: 기록 없이 지금 상태
        putConsent(user, "MARKETING", "{\"agreed\":false}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.agreed").value(false))
                .andExpect(jsonPath("$.data.termVersionId").value(nullValue()))
                .andExpect(jsonPath("$.data.withdrawnAt").value(nullValue()));
        assertThat(marketingRows(userId)).isEmpty();

        MvcResult agreed = putConsent(user, "MARKETING", "{\"agreed\":true,\"termVersionId\":4}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.code").value("MARKETING"))
                .andExpect(jsonPath("$.data.termVersionId").value(4))
                .andExpect(jsonPath("$.data.latestTermVersionId").value(4))
                .andExpect(jsonPath("$.data.agreed").value(true))
                .andExpect(jsonPath("$.data.withdrawnAt").value(nullValue()))
                .andReturn();
        Instant agreedAt = Instant.parse(read(agreed, "$.data.agreedAt"));

        // 같은 버전에 다시 동의: 행을 더하지 않고 처음 동의한 시각 그대로
        putConsent(user, "MARKETING", "{\"agreed\":true,\"termVersionId\":4}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.agreedAt").value(agreedAt.toString()));
        assertThat(marketingRows(userId)).hasSize(1);

        // 철회: termVersionId 없이, 마지막으로 동의한 버전으로 agreed=false
        MvcResult withdrawn = putConsent(user, "MARKETING", "{\"agreed\":false}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.agreed").value(false))
                .andExpect(jsonPath("$.data.termVersionId").value(4))
                .andExpect(jsonPath("$.data.agreedAt").value(nullValue()))
                .andReturn();
        Instant withdrawnAt = Instant.parse(read(withdrawn, "$.data.withdrawnAt"));
        assertThat(withdrawnAt).isAfterOrEqualTo(agreedAt);

        // 이미 철회: 행을 더하지 않음
        putConsent(user, "MARKETING", "{\"agreed\":false}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.withdrawnAt").value(withdrawnAt.toString()));

        // 조회에도 철회 상태
        mvc.perform(get("/api/me/consents").header(HttpHeaders.AUTHORIZATION, bearer(user)))
                .andExpect(jsonPath("$.data.consents[3].agreed").value(false))
                .andExpect(jsonPath("$.data.consents[3].termVersionId").value(4))
                .andExpect(jsonPath("$.data.consents[3].agreedAt").value(nullValue()))
                .andExpect(jsonPath("$.data.consents[3].withdrawnAt").value(withdrawnAt.toString()));

        // 다시 동의
        MvcResult again = putConsent(user, "MARKETING", "{\"agreed\":true,\"termVersionId\":4}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.agreed").value(true))
                .andExpect(jsonPath("$.data.withdrawnAt").value(nullValue()))
                .andReturn();
        assertThat(Instant.parse(read(again, "$.data.agreedAt"))).isAfterOrEqualTo(withdrawnAt);

        assertThat(marketingRows(userId))
                .extracting(r -> r.get("term_version_id"), r -> r.get("agreed"))
                .containsExactly(tuple(4L, true), tuple(4L, false), tuple(4L, true));
    }

    @Test
    void requiredTermCannotBeWithdrawnButCanBeAgreedAgain() throws Exception {
        MvcResult user = signedUp(uniqueEmail());
        int userId = read(user, "$.data.userId");

        putConsent(user, "SERVICE", "{\"agreed\":false}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("TERMS_REQUIRED"));
        // 이미 최신 버전에 동의: 그대로 200, 행 추가 없음
        putConsent(user, "SERVICE", "{\"agreed\":true,\"termVersionId\":1}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.agreed").value(true));
        assertThat(jdbc.queryForObject(
                        "SELECT count(*) FROM user_terms WHERE user_id = ? AND term_version_id = 1",
                        Integer.class,
                        userId))
                .isEqualTo(1);
    }

    @Test
    void agreeNeedsTheLatestVersionOfThatTerm() throws Exception {
        MvcResult user = signedUp(uniqueEmail());
        int userId = read(user, "$.data.userId");
        long oldMarketing = oldMarketingVersion();

        // termVersionId 없음 · 옛 버전 · 다른 약관 버전 · agreed 없음
        for (String body : List.of(
                "{\"agreed\":true}",
                "{\"agreed\":true,\"termVersionId\":%d}".formatted(oldMarketing),
                "{\"agreed\":true,\"termVersionId\":1}",
                "{\"termVersionId\":4}")) {
            putConsent(user, "MARKETING", body)
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
        }
        assertThat(marketingRows(userId)).isEmpty();

        // 옛 버전이 있어도 조회의 최신 버전은 그대로
        mvc.perform(get("/api/me/consents").header(HttpHeaders.AUTHORIZATION, bearer(user)))
                .andExpect(jsonPath("$.data.consents[3].latestTermVersionId").value(4));
        // 필수 약관에 agreed 없이: 철회로 보지 않고 INVALID_REQUEST
        putConsent(user, "SERVICE", "{\"termVersionId\":1}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
    }

    @Test
    void consentOnAnOldVersionMovesToLatestOrWithdrawsWithThatOldVersion() throws Exception {
        long oldMarketing = oldMarketingVersion();

        // 옛 버전에 동의한 사람 → 최신 버전에 동의하면 다른 상태라 행이 더해진다
        MvcResult a = signedUp(uniqueEmail());
        int aId = read(a, "$.data.userId");
        agreeDirectly(aId, oldMarketing);
        mvc.perform(get("/api/me/consents").header(HttpHeaders.AUTHORIZATION, bearer(a)))
                .andExpect(jsonPath("$.data.consents[3].agreed").value(true))
                .andExpect(jsonPath("$.data.consents[3].termVersionId").value(oldMarketing))
                .andExpect(jsonPath("$.data.consents[3].latestTermVersionId").value(4));
        putConsent(a, "MARKETING", "{\"agreed\":true,\"termVersionId\":4}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.termVersionId").value(4));
        assertThat(marketingRows(aId))
                .extracting(r -> r.get("term_version_id"), r -> r.get("agreed"))
                .containsExactly(tuple(oldMarketing, true), tuple(4L, true));

        // 옛 버전에 동의한 사람이 철회 → 철회 행은 마지막으로 동의한 옛 버전으로 (보낸 termVersionId는 쓰지 않음)
        MvcResult b = signedUp(uniqueEmail());
        int bId = read(b, "$.data.userId");
        agreeDirectly(bId, oldMarketing);
        putConsent(b, "MARKETING", "{\"agreed\":false,\"termVersionId\":4}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.agreed").value(false))
                .andExpect(jsonPath("$.data.termVersionId").value(oldMarketing));
        assertThat(marketingRows(bId))
                .extracting(r -> r.get("term_version_id"), r -> r.get("agreed"))
                .containsExactly(tuple(oldMarketing, true), tuple(oldMarketing, false));
    }

    @Test
    void withdrawnUserWithLeftoverTokenIs401() throws Exception {
        MvcResult user = signedUp(uniqueEmail());
        mvc.perform(delete("/api/me").header(HttpHeaders.AUTHORIZATION, bearer(user)))
                .andExpect(status().isNoContent());

        mvc.perform(get("/api/me/consents").header(HttpHeaders.AUTHORIZATION, bearer(user)))
                .andExpect(status().isUnauthorized());
        putConsent(user, "MARKETING", "{\"agreed\":true,\"termVersionId\":4}").andExpect(status().isUnauthorized());
    }

    @Test
    void unknownCodeIs404AndAnonymousIs401() throws Exception {
        MvcResult user = signedUp(uniqueEmail());

        putConsent(user, "NO_SUCH_TERM", "{\"agreed\":true,\"termVersionId\":4}")
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NOT_FOUND"));
        // code는 대소문자까지 같아야 함
        putConsent(user, "marketing", "{\"agreed\":false}").andExpect(status().isNotFound());

        mvc.perform(get("/api/me/consents")).andExpect(status().isUnauthorized());
        mvc.perform(put("/api/me/consents/MARKETING")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"agreed\":false}"))
                .andExpect(status().isUnauthorized());
    }

    private ResultActions putConsent(MvcResult user, String code, String body) throws Exception {
        return mvc.perform(put("/api/me/consents/{code}", code)
                .header(HttpHeaders.AUTHORIZATION, bearer(user))
                .contentType(MediaType.APPLICATION_JSON)
                .content(body));
    }

    private List<Map<String, Object>> marketingRows(int userId) {
        return jdbc.queryForList("""
                SELECT ut.term_version_id, ut.agreed FROM user_terms ut
                JOIN term_versions v ON v.id = ut.term_version_id JOIN terms t ON t.id = v.term_id
                WHERE ut.user_id = ? AND t.code = 'MARKETING' ORDER BY ut.id
                """, userId);
    }

    /** 시드 약관에 옛 버전이 없어서, 옛 버전에 동의해 둔 기록을 직접 만든다 */
    private void agreeDirectly(int userId, long termVersionId) {
        jdbc.update(
                "INSERT INTO user_terms (user_id, term_version_id, agreed) VALUES (?, ?, true)", userId, termVersionId);
    }

    /**
     * 마케팅 약관의 옛 버전(version 0, 시행일 지남). 테스트 DB에 남지만 최신 선택이 version DESC라 최신(version 1, id 4)은 그대로다. 최신
     * 선택 기준을 바꾸거나 시계를 2026-11-29 전으로 고정한 통합 테스트를 만들면 이 행을 같이 본다
     */
    private long oldMarketingVersion() {
        jdbc.update("""
                INSERT INTO term_versions (term_id, version, content, effective_at)
                SELECT id, 0, '옛 마케팅 약관', timestamptz '2020-01-01 00:00:00Z' FROM terms WHERE code = 'MARKETING'
                ON CONFLICT (term_id, version) DO NOTHING
                """);
        return jdbc.queryForObject(
                "SELECT v.id FROM term_versions v JOIN terms t ON t.id = v.term_id"
                        + " WHERE t.code = 'MARKETING' AND v.version = 0",
                Long.class);
    }
}
