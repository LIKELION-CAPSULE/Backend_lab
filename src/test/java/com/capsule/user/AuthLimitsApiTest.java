package com.capsule.user;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpHeaders;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;

/** 인증 요청 제한 · 출처 검사 (api.md 2 · 3 · 5 · 7 · 24 · 25, 2026-12-01 보안 리뷰) */
class AuthLimitsApiTest extends UserApiTestSupport {

    @Autowired
    StringRedisTemplate redis;

    @Test
    void loginLockIsPerAddress() throws Exception {
        String email = uniqueEmail();
        signedUp(email);
        for (int i = 0; i < 4; i++) {
            login(clientAddress, email, "wrong-password")
                    .andExpect(jsonPath("$.code").value("INVALID_CREDENTIALS"));
        }
        login(clientAddress, email, "wrong-password")
                .andExpect(jsonPath("$.code").value("LOGIN_LOCKED"));
        login(clientAddress, email, PASSWORD).andExpect(jsonPath("$.code").value("LOGIN_LOCKED"));

        // 남이 내 이메일로 틀려서 잠겨도, 다른 주소(내 기기)에서는 로그인된다
        login("10.200.0.1", email, PASSWORD).andExpect(status().isOk());
    }

    /** 이메일 칸에 "피해자이메일|피해자주소"를 넣어도 피해자의 주소별 틀린 횟수 · 잠금에 닿지 않는다 (키 이름이 겹치지 않게) */
    @Test
    void craftedEmailCannotTouchAnotherAddressCounter() throws Exception {
        String victim = uniqueEmail();
        signedUp(victim);
        String victimAddress = "10.203.0.1";
        for (int i = 0; i < 5; i++) {
            login("10.203.0.2", victim + "|" + victimAddress, "wrong-password");
        }

        login(victimAddress, victim, "typo-password")
                .andExpect(jsonPath("$.code").value("INVALID_CREDENTIALS"));
        login(victimAddress, victim, PASSWORD).andExpect(status().isOk());
    }

    @Test
    void manyAddressesLockTheEmail() throws Exception {
        String email = uniqueEmail();
        signedUp(email);
        for (int i = 1; i < 30; i++) {
            login("10.201.0." + i, email, "wrong-password")
                    .andExpect(jsonPath("$.code").value("INVALID_CREDENTIALS"));
        }
        login("10.201.0.30", email, "wrong-password")
                .andExpect(jsonPath("$.code").value("LOGIN_LOCKED"));
        login("10.201.1.1", email, PASSWORD)
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.code").value("LOGIN_LOCKED"));
    }

    @Test
    void oneAddressCannotTryManyEmails() throws Exception {
        for (int i = 0; i < 20; i++) {
            login(clientAddress, uniqueEmail(), "wrong-password").andExpect(status().isUnauthorized());
        }
        login(clientAddress, uniqueEmail(), "wrong-password")
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.code").value("TOO_MANY_REQUESTS"));
    }

    @Test
    void wrongCodesCarryOverToNewCodes() throws Exception {
        String email = uniqueEmail();
        for (int round = 0; round < 3; round++) {
            redis.delete("rl:email-verification:" + email); // 1분 제한은 이 테스트가 보는 것이 아님
            requestCode(email).andExpect(status().isAccepted());
            for (int i = 0; i < 4; i++) {
                confirm(email, "000000x").andExpect(jsonPath("$.code").value("INVALID_CODE"));
            }
            confirm(email, "000000x").andExpect(jsonPath("$.code").value("TOO_MANY_ATTEMPTS"));
        }
        // 24시간 15번: 새 번호도 못 받고 확인도 막힌다
        redis.delete("rl:email-verification:" + email);
        requestCode(email)
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.code").value("TOO_MANY_REQUESTS"));
        confirm(email, "000000x").andExpect(jsonPath("$.code").value("TOO_MANY_ATTEMPTS"));
    }

    @Test
    void oneAddressCannotSendManyMails() throws Exception {
        for (int i = 0; i < 20; i++) {
            requestCode(uniqueEmail()).andExpect(status().isAccepted());
        }
        requestCode(uniqueEmail())
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.code").value("TOO_MANY_REQUESTS"));
        // 비밀번호 재설정 메일(25)과 합산
        postJson("/api/auth/password/reset-request", "{\"email\":\"%s\"}".formatted(uniqueEmail()))
                .andExpect(status().isTooManyRequests());
        // 다른 주소는 그대로
        postJsonFrom("10.202.0.1", "/api/auth/email/verification", "{\"email\":\"%s\"}".formatted(uniqueEmail()))
                .andExpect(status().isAccepted());
    }

    @Test
    void passwordResetMailsPerEmailPerDay() throws Exception {
        String email = uniqueEmail(); // 가입하지 않은 이메일도 같은 제한
        for (int i = 0; i < 5; i++) {
            redis.delete("rl:password-reset:" + email);
            postJson("/api/auth/password/reset-request", "{\"email\":\"%s\"}".formatted(email))
                    .andExpect(status().isAccepted());
        }
        redis.delete("rl:password-reset:" + email);
        postJson("/api/auth/password/reset-request", "{\"email\":\"%s\"}".formatted(email))
                .andExpect(status().isTooManyRequests());
    }

    /**
     * CSRF 검사를 끈 대신(SecurityConfig), 리프레시 쿠키만으로 처리하는 갱신(7) · 로그아웃(24)을 다른 사이트가 사용자 브라우저로 부르면
     * CORS 필터가 컨트롤러 전에 403으로 막는다 (개발 서버는 쿠키가 SameSite=None이라 이것이 유일한 막이). 이 동작이 빠지지 않게 지킨다
     */
    @Test
    void otherSitesCannotUseTheRefreshCookie() throws Exception {
        Cookie refresh = refreshCookie(signedUp(uniqueEmail()));

        for (String origin : new String[] {"https://evil.example", "null"}) {
            mvc.perform(post("/api/auth/refresh").cookie(refresh).header("Origin", origin))
                    .andExpect(status().isForbidden())
                    .andExpect(header().doesNotExist(HttpHeaders.SET_COOKIE));
            mvc.perform(post("/api/auth/logout").cookie(refresh).header("Origin", origin))
                    .andExpect(status().isForbidden())
                    .andExpect(header().doesNotExist(HttpHeaders.SET_COOKIE));
        }

        mvc.perform(post("/api/auth/refresh").cookie(refresh)).andExpect(status().isOk()); // 쓰이지도 폐기되지도 않음
    }

    private ResultActions login(String address, String email, String password) throws Exception {
        return postJsonFrom(
                address, "/api/auth/email/login", "{\"email\":\"%s\",\"password\":\"%s\"}".formatted(email, password));
    }

    private ResultActions requestCode(String email) throws Exception {
        return postJson("/api/auth/email/verification", "{\"email\":\"%s\"}".formatted(email));
    }

    private ResultActions confirm(String email, String code) throws Exception {
        return postJson(
                "/api/auth/email/verification/confirm", "{\"email\":\"%s\",\"code\":\"%s\"}".formatted(email, code));
    }

    private static Cookie refreshCookie(MvcResult result) {
        Cookie cookie = result.getResponse().getCookie("refresh_token");
        assertThat(cookie).isNotNull();
        return cookie;
    }
}
