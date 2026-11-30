package com.capsule.credit.domain;

import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/** 운영 지급 기록 (credit_business_grants, ADR 0049). 누구에게 · 얼마 · 왜 · 누가. 지급 건(grantId)과 1:1 */
@Entity
@Table(name = "credit_business_grants")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class CreditBusinessGrant {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    private long userId;
    private long grantId;
    private int amount;
    private String reason;
    private String grantedBy;
    private Instant createdAt;

    public CreditBusinessGrant(long userId, long grantId, int amount, String reason, String grantedBy, Instant now) {
        this.userId = userId;
        this.grantId = grantId;
        this.amount = amount;
        this.reason = reason;
        this.grantedBy = grantedBy;
        this.createdAt = now;
    }
}
