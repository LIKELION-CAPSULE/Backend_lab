package com.capsule.credit.api;

import com.capsule.credit.api.CreditTypes.Credits;

/** 크레딧 요약 (api.md 8 · 16 · 33). */
public interface CreditQuery {

    /**
     * 지금 크레딧. 지난 출석분을 소멸한다 (배치 없음, ADR 0031) → 쓰기 트랜잭션 안에서 부를 것.
     * 출석분은 주지 않는다 (2026-11-29부터 버튼 api.md 53)
     */
    Credits current(long userId);
}
