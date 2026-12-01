package com.capsule.session.dto;

import java.time.Instant;

/** api.md 22 · 23 연결 끊기 · 연결 기록 */
public record ReportResponse(
        long connectionId,
        Instant startedAt,
        Instant endedAt,
        String endType,
        int connectedSeconds,
        int presentSeconds,
        int awaySeconds,
        int cameraOnSeconds,
        int messageCount,
        int returnCount,
        int tapCount,
        /** 이 메이트와의 첫 연결 (16 firstMeet과 같은 기준). 첫 만남에 EP.01 세계관이 열린다 (2026-12-01) */
        boolean firstMeet,
        MateRef mate,
        /** 이 연결의 장면 · 의상 (16 · 17 episode · outfit과 같은 값, 없으면 null. 2026-12-01) */
        String episode,
        OutfitView outfit,
        IntimacyView relation,
        String closingLine,
        /** closingLine을 미리 녹음한 음성 URL, 없으면 null (api.md 22 '한마디 음성', 2026-12-01) */
        String closingLineAudioUrl,
        ReferralRewardView referralReward,
        boolean betaFeedbackAvailable) {

    public record MateRef(long id, String name, String illustrationUrl, String myRole) {}
}
