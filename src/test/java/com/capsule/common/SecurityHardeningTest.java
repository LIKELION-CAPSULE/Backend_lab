package com.capsule.common;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.capsule.TestcontainersConfiguration;
import com.capsule.common.security.SecurityConfig;
import com.capsule.common.web.RequestBodyLimitFilter;
import java.io.IOException;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

/** 공용 보안 설정 (ADR 0052): 요청 본문 상한, actuator, CORS 허용 주소 검사 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
class SecurityHardeningTest {

    @Autowired
    MockMvc mvc;

    @Test
    void bodyOverLimitIs413BeforeReadingIt() throws Exception {
        String big = "{\"email\":\"" + "a".repeat((int) RequestBodyLimitFilter.MAX_BYTES) + "@example.com\"}";
        mvc.perform(post("/api/auth/email/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(big))
                .andExpect(status().isContentTooLarge())
                .andExpect(jsonPath("$.code").value("PAYLOAD_TOO_LARGE"));
    }

    @Test
    void bodyUnderLimitIsUntouched() throws Exception {
        mvc.perform(post("/api/auth/email/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"nobody@example.com\",\"password\":\"wrong-password\"}"))
                .andExpect(status().isUnauthorized());
    }

    /** 길이 없이(chunked) 온 본문: 읽는 동안 세다가 상한에서 끊는다 */
    @Test
    void chunkedBodyIsCutWhileReading() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/auth/email/login") {
            @Override
            public long getContentLengthLong() {
                return -1;
            }
        };
        request.setContent(new byte[(int) RequestBodyLimitFilter.MAX_BYTES + 1]);
        long[] readBytes = {0};
        new RequestBodyLimitFilter().doFilter(request, new MockHttpServletResponse(), (req, res) -> {
            var in = req.getInputStream();
            byte[] buf = new byte[4096];
            assertThatThrownBy(() -> {
                        int n;
                        while ((n = in.read(buf)) > 0) readBytes[0] += n;
                    })
                    .isInstanceOf(IOException.class)
                    .isInstanceOf(RequestBodyLimitFilter.BodyTooLargeException.class);
        });
        assertThat(readBytes[0]).isLessThanOrEqualTo(RequestBodyLimitFilter.MAX_BYTES);
    }

    @Test
    void actuatorOnlyServesHealth() throws Exception {
        mvc.perform(get("/actuator/health")).andExpect(status().isOk());
        mvc.perform(get("/actuator/info").with(jwt().jwt(j -> j.subject("1")))).andExpect(status().isForbidden());
        mvc.perform(get("/actuator/info")).andExpect(status().isUnauthorized());
    }

    @Test
    void wildcardCorsOriginFailsAtStartup() {
        assertThatThrownBy(() -> new SecurityConfig().corsConfigurationSource(List.of("https://ok.example", "*")))
                .isInstanceOf(IllegalStateException.class);
        assertThat(new SecurityConfig().corsConfigurationSource(List.of(" https://ok.example ", "")))
                .isNotNull();
    }

    /** 40 · 51 · 57이 PUT이다. 허용 메서드에 없으면 다른 주소의 브라우저 요청은 사전 확인(preflight)에서 막힌다 */
    @Test
    void corsAllowsEveryMethodTheApiUses() {
        var cors = new SecurityConfig()
                .corsConfigurationSource(List.of("https://ok.example"))
                .getCorsConfiguration(new MockHttpServletRequest("PUT", "/api/consents"));
        assertThat(cors.getAllowedMethods()).contains("GET", "POST", "PUT", "PATCH", "DELETE");
    }
}
