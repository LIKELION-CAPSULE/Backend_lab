package com.capsule.user.controller;

import jakarta.servlet.http.HttpServletRequest;

/**
 * 요청 제한에 쓰는 접속 주소 (api.md 2 · 5 · 25 · 39 · 45).
 * Railway 프록시 뒤라 getRemoteAddr()는 프록시 주소일 수 있다. X-Forwarded-For의 맨 오른쪽 = 프록시가 직접 붙인 보낸 쪽 주소
 * (앞쪽 값은 보내는 쪽이 꾸밀 수 있음). 헤더가 없으면(로컬 · 테스트, 또는 forward-headers-strategy가 헤더를 이미 풀어 둔 경우) 접속 주소
 */
public final class ClientAddress {

    private ClientAddress() {}

    public static String of(HttpServletRequest http) {
        String forwarded = http.getHeader("X-Forwarded-For");
        if (forwarded == null || forwarded.isBlank()) return http.getRemoteAddr();
        String[] hops = forwarded.split(",");
        String last = hops[hops.length - 1].strip();
        return last.isEmpty() ? http.getRemoteAddr() : last;
    }
}
