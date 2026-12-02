package com.capsule.common.web;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.net.InetAddress;
import java.net.UnknownHostException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Enumeration;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * 요청 제한에 쓰는 접속 주소 (api.md 2 · 5 · 25 · 39 · 45 · 52, ADR 0052).
 *
 * <ol>
 *   <li>프론트 프록시(Vercel 함수 · Cloudflare Worker)가 공유 비밀 {@code X-Capsule-Proxy-Secret}과 함께 보낸
 *       {@code X-Capsule-Client-Ip}. 프록시를 거치면 백엔드에는 프록시 주소만 보여 주소당 제한이 사용자 전체 공용이 됐다 (12/2)
 *   <li>X-Forwarded-For 맨 오른쪽 = Railway 엣지가 붙인 보낸 쪽 주소 (앞쪽 값은 보내는 쪽이 꾸밀 수 있음). 같은 헤더가 여러 줄이면 마지막 줄
 *   <li>헤더가 없으면(로컬 · 테스트, 또는 forward-headers-strategy가 이미 풀어 둔 경우) 접속 주소
 * </ol>
 *
 * 비밀이 비었거나 다르거나, 주소가 IP 하나의 모양이 아니면 1을 건너뛴다(하위 호환: 비밀을 넣기 전과 같다)
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 10) // ForwardedHeaderFilter(가장 먼저) 다음
public class ClientIp extends OncePerRequestFilter {

    static final String CLIENT_IP = "X-Capsule-Client-Ip";
    static final String PROXY_SECRET = "X-Capsule-Proxy-Secret";
    private static final String ATTR = ClientIp.class.getName();

    private final byte[] secret;

    public ClientIp(@Value("${capsule.proxy.secret:}") String secret) {
        this.secret = secret.strip().getBytes(StandardCharsets.UTF_8);
    }

    public static String of(HttpServletRequest http) {
        if (http.getAttribute(ATTR) instanceof String proxied) return proxied;
        String last = null;
        Enumeration<String> lines = http.getHeaders("X-Forwarded-For");
        while (lines != null && lines.hasMoreElements()) {
            String line = lines.nextElement();
            if (line != null && !line.isBlank()) last = line;
        }
        if (last == null) return http.getRemoteAddr();
        String[] hops = last.split(",");
        String rightmost = hops[hops.length - 1].strip();
        return rightmost.isEmpty() ? http.getRemoteAddr() : rightmost;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String sent = request.getHeader(PROXY_SECRET);
        if (secret.length > 0
                && sent != null
                && MessageDigest.isEqual(secret, sent.strip().getBytes(StandardCharsets.UTF_8))) {
            String ip = literal(request.getHeader(CLIENT_IP));
            if (ip != null) request.setAttribute(ATTR, ip);
        }
        chain.doFilter(request, response);
    }

    /** IP 하나면 정규화한 값, 아니면 null. 이름 조회(DNS)는 하지 않는다 */
    static String literal(String value) {
        if (value == null) return null;
        String s = value.strip();
        if (s.isEmpty() || s.length() > 45) return null;
        if (s.indexOf(':') < 0) return ipv4(s);
        if (!s.matches("[0-9A-Fa-f:.]+")) return null;
        try {
            // 대괄호로 감싸면 IPv6 숫자로만 읽고, 아니면 이름 조회 없이 예외
            return InetAddress.getByName("[" + s + "]").getHostAddress();
        } catch (UnknownHostException e) {
            return null;
        }
    }

    private static String ipv4(String s) {
        String[] parts = s.split("\\.", -1);
        if (parts.length != 4) return null;
        StringBuilder out = new StringBuilder();
        for (String p : parts) {
            if (!p.matches("\\d{1,3}")) return null;
            int n = Integer.parseInt(p);
            if (n > 255) return null;
            if (!out.isEmpty()) out.append('.');
            out.append(n);
        }
        return out.toString();
    }
}
