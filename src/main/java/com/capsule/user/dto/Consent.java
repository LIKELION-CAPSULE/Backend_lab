package com.capsule.user.dto;

import java.time.Instant;

/**
 * 약관 하나의 동의 상태 (api.md 56 `consents[]` · 57 응답). termVersionId는 마지막으로 동의하거나 철회한 버전(기록 없으면 null),
 * agreedAt은 지금 동의 상태일 때만, withdrawnAt은 마지막 기록이 철회일 때만
 */
public record Consent(
        String code,
        String name,
        boolean required,
        Long termVersionId,
        long latestTermVersionId,
        boolean agreed,
        Instant agreedAt,
        Instant withdrawnAt) {}
