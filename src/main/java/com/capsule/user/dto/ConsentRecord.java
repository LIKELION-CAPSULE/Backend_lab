package com.capsule.user.dto;

import java.time.Instant;

/** 약관 하나의 user_terms 마지막 행 (어느 버전이든). agreed=false면 철회 기록 */
public record ConsentRecord(String code, long termVersionId, boolean agreed, Instant createdAt) {}
