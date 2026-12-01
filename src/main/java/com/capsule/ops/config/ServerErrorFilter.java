package com.capsule.ops.config;

import com.capsule.ops.service.OpsSignals;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/** 서버 오류(5xx)를 센다: 5분에 20번이면 #장애 (ADR 0056). 응답은 건드리지 않는다 */
@Component
@RequiredArgsConstructor
public class ServerErrorFilter extends OncePerRequestFilter {

    private final OpsSignals signals;

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        signals.total("requests"); // 오류 비율의 분모
        try {
            chain.doFilter(request, response);
        } catch (IOException | ServletException | RuntimeException e) {
            signals.count("server-error");
            throw e;
        }
        if (response.getStatus() >= 500) signals.count("server-error");
    }
}
