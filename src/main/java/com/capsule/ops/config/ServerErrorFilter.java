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
import org.springframework.web.servlet.DispatcherServlet;

/** 서버 오류(5xx)를 센다: 5분에 20번 · 2%면 #장애, 종류마다 처음 한 건도 #장애 (ADR 0056, analytics.md). 응답은 건드리지 않는다 */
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
            failed(request, 500, e);
            throw e;
        }
        if (response.getStatus() >= 500)
            // 예외 처리기(GlobalExceptionHandler)가 500으로 바꾼 예외는 DispatcherServlet이 요청 속성에 남긴다
            failed(request, response.getStatus(), (Throwable)
                    request.getAttribute(DispatcherServlet.EXCEPTION_ATTRIBUTE));
    }

    private void failed(HttpServletRequest request, int status, Throwable error) {
        signals.count("server-error");
        signals.serverError(status + " " + request.getMethod() + " " + OpsSignals.path(request.getRequestURI()), error);
    }
}
