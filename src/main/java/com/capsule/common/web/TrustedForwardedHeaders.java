package com.capsule.common.web;

import jakarta.servlet.DispatcherType;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.Collections;
import java.util.Enumeration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;
import org.springframework.web.filter.ForwardedHeaderFilter;

/**
 * 프록시 헤더 (server.forward-headers-strategy: framework, 개발 서버 = 베타 서버). Spring의 ForwardedHeaderFilter는 표준 헤더
 * {@code Forwarded}를 X-Forwarded-*보다 먼저 믿는데, Railway는 X-Forwarded-For를 자기가 덮어쓰고 {@code Forwarded}는 보낸 쪽 값을
 * 그대로 넘긴다. 그래서 {@code Forwarded: for=<아무 주소>}를 붙이면 접속 주소가 바뀌어 주소당 요청 제한(로그인 · 메일 · 초대 코드)을
 * 그냥 넘었다 (12/2 운영에서 확인: 1분 60번 제한에 64번 모두 200, X-Forwarded-For · X-Real-IP 위조는 막힘).
 * 같은 필터를 쓰되 {@code Forwarded}만 안 보이게 한다. 이 빈이 있으면 Boot는 자기 필터를 만들지 않는다
 */
@Configuration
@ConditionalOnProperty(name = "server.forward-headers-strategy", havingValue = "framework")
public class TrustedForwardedHeaders {

    static final String FORWARDED = "Forwarded";

    /** 반환 타입의 제네릭이 ForwardedHeaderFilter 그대로여야 Boot의 @ConditionalOnMissingFilterBean이 알아보고 자기 필터를 안 만든다 */
    @Bean
    public FilterRegistrationBean<ForwardedHeaderFilter> trustedForwardedHeaderFilter() {
        FilterRegistrationBean<ForwardedHeaderFilter> registration =
                new FilterRegistrationBean<>(new WithoutForwarded());
        // Boot가 만드는 것과 같게: 가장 먼저, 오류 · 비동기(SSE) 디스패치에도
        registration.setDispatcherTypes(DispatcherType.REQUEST, DispatcherType.ASYNC, DispatcherType.ERROR);
        registration.setOrder(Ordered.HIGHEST_PRECEDENCE);
        return registration;
    }

    /** X-Forwarded-*만 믿는 ForwardedHeaderFilter */
    public static class WithoutForwarded extends ForwardedHeaderFilter {

        @Override
        protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
                throws ServletException, IOException {
            super.doFilterInternal(
                    new HttpServletRequestWrapper(request) {
                        @Override
                        public String getHeader(String name) {
                            return FORWARDED.equalsIgnoreCase(name) ? null : super.getHeader(name);
                        }

                        @Override
                        public Enumeration<String> getHeaders(String name) {
                            return FORWARDED.equalsIgnoreCase(name)
                                    ? Collections.emptyEnumeration()
                                    : super.getHeaders(name);
                        }

                        @Override
                        public Enumeration<String> getHeaderNames() {
                            return Collections.enumeration(Collections.list(super.getHeaderNames()).stream()
                                    .filter(n -> !FORWARDED.equalsIgnoreCase(n))
                                    .toList());
                        }
                    },
                    response,
                    chain);
        }
    }
}
