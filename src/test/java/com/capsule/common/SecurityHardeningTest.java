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
import com.capsule.common.web.ClientIp;
import com.capsule.common.web.RequestBodyLimitFilter;
import jakarta.servlet.http.HttpServletRequest;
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
    void anEncodedPathStillGetsTheBodyLimit() throws Exception {
        // /%61pi/... 는 라우팅이 /api/...로 가는데 날 것의 URI로 보면 상한이 빠졌다 (12/2 운영에서 100KB 본문이 읽힘)
        for (String uri : List.of("/%61pi/auth/email/login", "/api/auth/email/login")) {
            MockHttpServletRequest request = new MockHttpServletRequest("POST", uri);
            request.setContent(new byte[(int) RequestBodyLimitFilter.MAX_BYTES + 1]);
            MockHttpServletResponse response = new MockHttpServletResponse();
            new RequestBodyLimitFilter().doFilter(request, response, (req, res) -> {});
            assertThat(response.getStatus()).as(uri).isEqualTo(413);
        }
        MockHttpServletRequest internal = new MockHttpServletRequest("POST", "/internal/llm-lab/api/characters");
        internal.setContent(new byte[(int) RequestBodyLimitFilter.MAX_BYTES + 1]);
        MockHttpServletResponse ok = new MockHttpServletResponse();
        new RequestBodyLimitFilter().doFilter(internal, ok, (req, res) -> {});
        assertThat(ok.getStatus()).isEqualTo(200); // 실험실 · 관리용은 큰 본문(캐릭터 설정)을 받는다
    }

    @Test
    void aForwardedHeaderCannotChangeTheClientAddress() throws Exception {
        // Railway는 X-Forwarded-For를 덮어쓰지만 Forwarded는 보낸 쪽 값을 넘긴다: 그걸 믿으면 주소당 요청 제한을 넘었다 (12/2)
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/auth/email/login");
        request.setRemoteAddr("10.0.0.1");
        request.addHeader("X-Forwarded-For", "198.51.100.7");
        request.addHeader("Forwarded", "for=203.0.113.9");
        String[] seen = {null};
        new com.capsule.common.web.TrustedForwardedHeaders.WithoutForwarded()
                .doFilter(request, new MockHttpServletResponse(), (req, res) -> seen[0] = req.getRemoteAddr());
        assertThat(seen[0]).isEqualTo("198.51.100.7");
    }

    /** 프론트 프록시가 넘긴 사용자 주소는 공유 비밀이 맞을 때만. 아니면 X-Forwarded-For 맨 오른쪽(Railway 엣지) 그대로 */
    @Test
    void proxyClientIpNeedsTheSharedSecret() throws Exception {
        String s = "0123456789abcdef0123456789abcdef";
        ClientIp filter = new ClientIp(s);
        assertThat(seenIp(filter, s, "203.0.113.9")).isEqualTo("203.0.113.9");
        assertThat(seenIp(filter, s, " 2001:db8::1 ")).isEqualTo("2001:db8::1");
        assertThat(seenIp(filter, "wrong", "203.0.113.9")).isEqualTo("198.51.100.7");
        assertThat(seenIp(filter, null, "203.0.113.9")).isEqualTo("198.51.100.7");
        // IP 하나가 아니면 버린다 (이름 조회도 안 함)
        for (String bad : List.of("203.0.113.9, 10.0.0.1", "999.1.1.1", "example.com", "1:2:zz", "", "1.2.3"))
            assertThat(seenIp(filter, s, bad)).as(bad).isEqualTo("198.51.100.7");
        // 비밀을 넣기 전(빈 값)에는 누가 보내도 안 믿는다. 짧은 비밀은 시작 실패
        assertThat(seenIp(new ClientIp(""), "", "203.0.113.9")).isEqualTo("198.51.100.7");
        assertThatThrownBy(() -> new ClientIp("short")).isInstanceOf(IllegalStateException.class);
    }

    private static String seenIp(ClientIp filter, String secret, String clientIp) throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/auth/email/login");
        request.setRemoteAddr("10.0.0.1");
        request.addHeader("X-Forwarded-For", "1.1.1.1, 198.51.100.7");
        if (secret != null) request.addHeader("X-Capsule-Proxy-Secret", secret);
        request.addHeader("X-Capsule-Client-Ip", clientIp);
        String[] seen = {null};
        filter.doFilter(
                request, new MockHttpServletResponse(), (req, res) -> seen[0] = ClientIp.of((HttpServletRequest) req));
        return seen[0];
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
