package com.capsule.user.controller;

import jakarta.servlet.http.HttpServletRequest;
import java.util.Enumeration;

/**
 * 요청 제한에 쓰는 접속 주소 (api.md 2 · 5 · 25 · 39 · 45).
 * Railway 프록시 뒤라 getRemoteAddr()는 프록시 주소일 수 있다. X-Forwarded-For의 맨 오른쪽 = 프록시가 직접 붙인 보낸 쪽 주소
 * (앞쪽 값은 보내는 쪽이 꾸밀 수 있음). 같은 헤더가 여러 줄이면 마지막 줄(프록시가 새 줄로 붙인 경우).
 * 헤더가 없으면(로컬 · 테스트, 또는 forward-headers-strategy가 헤더를 이미 풀어 둔 경우) 접속 주소
 */
public final class ClientAddress {

    private ClientAddress() {}

    public static String of(HttpServletRequest http) {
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
}
