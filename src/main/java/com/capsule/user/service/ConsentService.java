package com.capsule.user.service;

import com.capsule.common.error.ApiException;
import com.capsule.common.error.CommonErrorCode;
import com.capsule.user.domain.UserErrorCode;
import com.capsule.user.dto.Consent;
import com.capsule.user.dto.ConsentRecord;
import com.capsule.user.dto.ConsentRequest;
import com.capsule.user.dto.ConsentsResponse;
import com.capsule.user.dto.TermVersion;
import com.capsule.user.repository.TermsRepository;
import java.time.Clock;
import java.time.Instant;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 약관 동의 내역 · 선택 약관 동의/철회 (api.md 56 · 57). 대상은 지금 시행 중인 약관(1 `GET /api/terms`와 같은 약관 · 같은 순서)이고, 상태는 그
 * 약관(어느 버전이든)의 user_terms 마지막 행으로 정한다. user_terms는 추가만 하는 기록이라 철회도 agreed=false 행이다
 */
@Service
@RequiredArgsConstructor
public class ConsentService {

    private final TermsRepository terms;
    private final Clock clock;

    @Transactional(readOnly = true)
    public ConsentsResponse list(long userId) {
        if (!terms.isActiveUser(userId)) {
            throw new ApiException(CommonErrorCode.UNAUTHORIZED);
        }
        Map<String, ConsentRecord> last = terms.lastRecords(userId);
        return new ConsentsResponse(terms.latestVersions(Instant.now(clock)).stream()
                .map(t -> toConsent(t, last.get(t.code())))
                .toList());
    }

    /** 57 '서버가 하는 일' 순서대로. 지금 상태와 같으면 행을 더하지 않고 지금 상태를 돌려준다 */
    @Transactional
    public Consent update(long userId, String code, ConsentRequest req) {
        if (!terms.lockActiveUser(userId)) {
            throw new ApiException(CommonErrorCode.UNAUTHORIZED);
        }
        TermVersion term = terms.latestVersions(Instant.now(clock)).stream()
                .filter(t -> t.code().equals(code))
                .findFirst()
                .orElseThrow(() -> new ApiException(CommonErrorCode.NOT_FOUND));
        if (req == null || req.agreed() == null) {
            throw new ApiException(CommonErrorCode.INVALID_REQUEST);
        }
        ConsentRecord last = terms.lastRecords(userId).get(code);
        if (req.agreed()) {
            if (req.termVersionId() == null || req.termVersionId() != term.termVersionId()) {
                throw new ApiException(CommonErrorCode.INVALID_REQUEST);
            }
            if (last != null && last.agreed() && last.termVersionId() == term.termVersionId()) {
                return toConsent(term, last);
            }
            return toConsent(term, terms.record(userId, code, term.termVersionId(), true));
        }
        if (term.required()) {
            throw new ApiException(UserErrorCode.TERMS_REQUIRED);
        }
        if (last == null || !last.agreed()) {
            return toConsent(term, last); // 이미 철회했거나 동의한 적 없음
        }
        // 철회는 마지막으로 동의한 버전으로 남긴다
        return toConsent(term, terms.record(userId, code, last.termVersionId(), false));
    }

    private static Consent toConsent(TermVersion term, ConsentRecord last) {
        boolean agreed = last != null && last.agreed();
        return new Consent(
                term.code(),
                term.name(),
                term.required(),
                last == null ? null : last.termVersionId(),
                term.termVersionId(),
                agreed,
                agreed ? last.createdAt() : null,
                last != null && !last.agreed() ? last.createdAt() : null);
    }
}
