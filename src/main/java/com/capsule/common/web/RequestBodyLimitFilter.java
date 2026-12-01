package com.capsule.common.web;

import com.capsule.common.error.CommonErrorCode;
import com.capsule.common.error.ErrorResponse;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ReadListener;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletInputStream;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import jakarta.servlet.http.HttpServletResponse;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.util.UrlPathHelper;

/**
 * 공개 API(/api/**) 요청 본문 상한 64KB (api.md 공통 규칙 413 PAYLOAD_TOO_LARGE, 2026-12-01 보안 리뷰).
 * Tomcat은 JSON 본문 크기를 제한하지 않아서, 아주 큰 본문(예: 수백만 개짜리 배열)을 보내면 서버 메모리를 쓴다.
 * Content-Length가 있으면 읽기 전에 413. 없으면(chunked) 읽는 동안 세다가 넘으면 {@link BodyTooLargeException}을 던지고
 * GlobalExceptionHandler가 413으로 바꾼다. 실험실 · 관리용(/internal/**)은 캐릭터 설정처럼 큰 본문을 받아서 제외
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 20)
public class RequestBodyLimitFilter extends OncePerRequestFilter {

    public static final long MAX_BYTES = 64 * 1024;

    /**
     * 디코딩한 경로로 본다: 날 것의 URI로 보면 /%61pi/auth/email/login처럼 한 글자만 인코딩해도 라우팅은 /api/...로 가면서 상한은
     * 빠졌다 (12/2 운영에서 100KB 본문이 그대로 읽힘). 그래서 거꾸로 /internal/**만 빼고 전부 센다
     */
    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return UrlPathHelper.defaultInstance.getPathWithinApplication(request).startsWith("/internal/");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        long length = request.getContentLengthLong();
        if (length > MAX_BYTES) {
            ErrorResponse.write(response, CommonErrorCode.PAYLOAD_TOO_LARGE);
            return;
        }
        chain.doFilter(length < 0 ? new Limited(request) : request, response);
    }

    /** 읽은 바이트가 상한을 넘으면 던지는 예외 (본문을 읽는 쪽 예외의 원인으로 들어간다) */
    public static class BodyTooLargeException extends IOException {
        public BodyTooLargeException() {
            super("요청 본문이 " + MAX_BYTES + "바이트를 넘음");
        }
    }

    private static class Limited extends HttpServletRequestWrapper {

        private ServletInputStream stream;

        Limited(HttpServletRequest request) {
            super(request);
        }

        @Override
        public ServletInputStream getInputStream() throws IOException {
            if (stream == null) stream = new Counting(super.getInputStream());
            return stream;
        }

        @Override
        public BufferedReader getReader() throws IOException {
            String encoding = getCharacterEncoding();
            Charset charset = encoding == null ? StandardCharsets.UTF_8 : Charset.forName(encoding);
            return new BufferedReader(new InputStreamReader(getInputStream(), charset));
        }
    }

    private static class Counting extends ServletInputStream {

        private final ServletInputStream in;
        private long read;

        Counting(ServletInputStream in) {
            this.in = in;
        }

        @Override
        public int read() throws IOException {
            int b = in.read();
            if (b >= 0) count(1);
            return b;
        }

        @Override
        public int read(byte[] buf, int off, int len) throws IOException {
            int n = in.read(buf, off, len);
            if (n > 0) count(n);
            return n;
        }

        private void count(int n) throws IOException {
            read += n;
            if (read > MAX_BYTES) throw new BodyTooLargeException();
        }

        @Override
        public boolean isFinished() {
            return in.isFinished();
        }

        @Override
        public boolean isReady() {
            return in.isReady();
        }

        @Override
        public void setReadListener(ReadListener listener) {
            in.setReadListener(listener);
        }
    }
}
