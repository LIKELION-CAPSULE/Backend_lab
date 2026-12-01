package com.capsule.user.api;

import java.time.Instant;

/**
 * 가입 완료 (명세 3 이메일 · 49 카카오). 운영 신호(ops, analytics.md signup_completed)가 받는다.
 *
 * @param method EMAIL · KAKAO
 */
public record UserSignedUpEvent(long userId, String method, Instant at) {}
