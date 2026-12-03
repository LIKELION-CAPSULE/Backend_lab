package com.capsule.session.dto;

import com.capsule.credit.api.CreditTypes.Credits;
import com.capsule.user.api.UserTypes.SettingsInfo;
import java.time.Instant;
import java.util.List;

/**
 * api.md 16 연결 시작. settings = 29의 설정 전체 (2026-11-23).
 * backgrounds = 메이트 배경 전체, background = 지금 배경 code (없는 메이트면 빈 목록 · null, ADR 0032).
 * episode = 이 연결의 장면 코드, outfit = 그 장면의 의상 (없으면 null). 의상 모델이 있으면 mate의 모델 칸이 그 모델 (ADR 0041).
 * intro = 그 장면의 도입 나레이션, 이 장면으로 처음 연결할 때만 (없으면 null, 2026-12-03)
 */
public record StartResponse(
        long connectionId,
        Instant startedAt,
        Figure mate,
        Figure avatar,
        Me me,
        SettingsInfo settings,
        Instant serverTime,
        boolean firstMeet,
        ReactionView greeting,
        Integer minorRemainingSeconds,
        IntimacyView.Now relation,
        Credits credits,
        List<BackgroundView> backgrounds,
        String background,
        String episode,
        OutfitView outfit,
        IntroView intro) {}
