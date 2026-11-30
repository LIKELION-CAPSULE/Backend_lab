package com.capsule.user;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.capsule.TestcontainersConfiguration;
import com.capsule.content.api.AvatarQuery;
import com.capsule.user.api.ActiveSessionLookup;
import com.capsule.user.client.FakeEmailSender;
import com.jayway.jsonpath.JsonPath;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;

/** user 모듈 통합 테스트 공통. 다른 모듈 계약은 목. 테스트 클래스끼리 같은 목을 써서 컨텍스트를 하나로 재사용한다 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
abstract class UserApiTestSupport {

    static final String PASSWORD = "capsule1234";
    static final String ADULT_BIRTH_DATE = "2001-04-10";

    @MockitoBean
    AvatarQuery avatarQuery;

    @MockitoBean
    ActiveSessionLookup activeSessionLookup;

    @Autowired
    MockMvc mvc;

    @Autowired
    FakeEmailSender emailSender;

    static String uniqueEmail() {
        return "u" + UUID.randomUUID().toString().substring(0, 12) + "@example.com";
    }

    /**
     * 이 테스트의 접속 주소. 로그인 · 메일 요청 제한이 접속 주소마다 걸려서(api.md 2 · 5 · 25), 테스트끼리 한도를 나눠 쓰지 않게
     * 테스트(인스턴스)마다 다른 주소로 보낸다
     */
    final String clientAddress = "10.%d.%d.%d"
            .formatted(
                    ThreadLocalRandom.current().nextInt(256),
                    ThreadLocalRandom.current().nextInt(256),
                    ThreadLocalRandom.current().nextInt(1, 255));

    ResultActions postJson(String url, String body) throws Exception {
        return postJsonFrom(clientAddress, url, body);
    }

    ResultActions postJsonFrom(String address, String url, String body) throws Exception {
        return mvc.perform(
                post(url).contentType(MediaType.APPLICATION_JSON).content(body).with(r -> {
                    r.setRemoteAddr(address);
                    return r;
                }));
    }

    String verificationToken(String email) throws Exception {
        postJson("/api/auth/email/verification", "{\"email\":\"%s\"}".formatted(email))
                .andExpect(status().isAccepted());
        String code = emailSender.lastCode(email).orElseThrow();
        MvcResult result = postJson(
                        "/api/auth/email/verification/confirm",
                        "{\"email\":\"%s\",\"code\":\"%s\"}".formatted(email, code))
                .andExpect(status().isOk())
                .andReturn();
        return read(result, "$.data.verificationToken");
    }

    ResultActions signup(String verificationToken, String password, String nickname, String termIds) throws Exception {
        return signup(verificationToken, password, nickname, termIds, ADULT_BIRTH_DATE);
    }

    ResultActions signup(String verificationToken, String password, String nickname, String termIds, String birthDate)
            throws Exception {
        return postJson("/api/auth/email/signup", """
                {"verificationToken":"%s","password":"%s","nickname":"%s","agreedTermVersionIds":%s,
                 "birthDate":"%s","deviceHash":"%s"}
                """.formatted(
                        verificationToken, password, nickname, termIds, birthDate, deviceHash()));
    }

    static String deviceHash() {
        return "dev-" + UUID.randomUUID();
    }

    static String kakaoBody(String code) {
        return """
                {"code":"%s","redirectUri":"http://localhost/oauth/kakao","deviceHash":"%s"}
                """.formatted(code, deviceHash());
    }

    /** 6이 새 사용자에게 준 가입 토큰 (403 KAKAO_SIGNUP_REQUIRED, 2026-11-26) */
    String kakaoSignupToken(String code) throws Exception {
        MvcResult r = postJson("/api/auth/social/KAKAO", kakaoBody(code))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("KAKAO_SIGNUP_REQUIRED"))
                .andReturn();
        return read(r, "$.detail.signupToken");
    }

    ResultActions kakaoSignup(String signupToken, String termIds) throws Exception {
        return postJson("/api/auth/social/KAKAO/signup", """
                {"signupToken":"%s","agreedTermVersionIds":%s,"deviceHash":"%s"}
                """.formatted(signupToken, termIds, deviceHash()));
    }

    /** 카카오로 새로 가입까지 (6 → 49, 필수 약관 1 · 2 · 3 동의) */
    MvcResult kakaoSignedUp(String code) throws Exception {
        return kakaoSignup(kakaoSignupToken(code), "[1,2,3]")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.isNewUser").value(true))
                .andReturn();
    }

    /** 가입까지 마친 사용자의 응답 (accessToken, userId) */
    MvcResult signedUp(String email) throws Exception {
        return signup(verificationToken(email), PASSWORD, "승희", "[1,2,3]")
                .andExpect(status().isCreated())
                .andReturn();
    }

    static <T> T read(MvcResult result, String path) throws Exception {
        return JsonPath.read(result.getResponse().getContentAsString(), path);
    }

    static String bearer(MvcResult loginResult) throws Exception {
        return "Bearer " + read(loginResult, "$.data.accessToken");
    }
}
