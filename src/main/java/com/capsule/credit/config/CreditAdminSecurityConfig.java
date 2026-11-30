package com.capsule.credit.config;

import com.capsule.common.error.ErrorResponse;
import jakarta.servlet.http.HttpServletResponse;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.security.authorization.AuthorizationDecision;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;

/**
 * 운영 지급 관리용 API(/internal/credit/**, ADR 0049) 전용 보안 체인. 토큰은 콘텐츠 관리용 API(ADR 0033)와 같은
 * capsule.content.admin.token을 쓴다 (운영 토큰 하나). 없으면 이 체인도 API도 없다
 */
@Configuration
@ConditionalOnProperty(name = "capsule.content.admin.token")
public class CreditAdminSecurityConfig {

    @Bean
    @Order(2)
    public SecurityFilterChain creditAdminSecurity(
            HttpSecurity http, @Value("${capsule.content.admin.token}") String token) throws Exception {
        http.securityMatcher("/internal/credit/**")
                .csrf(csrf -> csrf.disable()) // 도구가 토큰으로만 부름
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(a -> a.anyRequest().access((auth, ctx) -> {
                    String h = ctx.getRequest().getHeader("Authorization");
                    boolean ok = token != null
                            && !token.isBlank()
                            && h != null
                            && h.startsWith("Bearer ")
                            && MessageDigest.isEqual(
                                    h.substring(7).trim().getBytes(StandardCharsets.UTF_8),
                                    token.getBytes(StandardCharsets.UTF_8));
                    return new AuthorizationDecision(ok);
                }))
                .exceptionHandling(e -> e.authenticationEntryPoint((request, response, ex) -> ErrorResponse.write(
                                response, HttpServletResponse.SC_UNAUTHORIZED, "CONTENT_ADMIN_TOKEN_REQUIRED"))
                        .accessDeniedHandler((request, response, ex) -> ErrorResponse.write(
                                response, HttpServletResponse.SC_UNAUTHORIZED, "CONTENT_ADMIN_TOKEN_REQUIRED")));
        return http.build();
    }
}
