package com.capsule.dialogue.dto;

import java.time.Instant;
import java.util.List;

/**
 * 50 · 51 에피소드 목록 (ADR 0039). 친밀도 단계로 열리고, 열린 장면은 언제든 고를 수 있다 (2026-12-03)
 *
 * @param current 다음 연결에서 쓸 장면 코드 (에피소드가 없는 메이트면 null)
 * @param selectable 고를 수 있는지 (에피소드가 있는 메이트면 true. 장면마다는 episodes[].unlocked)
 * @param stage 지금 친밀도 단계
 */
public record EpisodesResponse(String current, boolean selectable, int stage, List<Item> episodes) {

    /**
     * @param unlockStage 이 친밀도 단계부터 열림
     * @param background 이 장면의 배경, 장면에 없거나 아직 등록 안 됐으면 null (ADR 0041)
     * @param outfit 이 장면의 의상, 장면에 없거나 아직 등록 안 됐으면 null (ADR 0041)
     * @param place 장소 이름 · summary 한 줄 소개 · sampleLine 대사 예시 (없으면 null, 2026-11-29)
     * @param unlockedAt 이 장면이 열린 때 = unlockStage에 처음 닿은 때 (잠겼거나 모르면 null)
     */
    public record Item(
            String code,
            String title,
            int unlockStage,
            boolean unlocked,
            Look background,
            Look outfit,
            String place,
            String summary,
            String sampleLine,
            Instant unlockedAt) {}

    /** 배경 · 의상 하나: code · 표시 이름 · 그림 주소(없으면 null) */
    public record Look(String code, String name, String imageUrl) {}

    /** 51 요청 본문 */
    public record ChooseRequest(
            @jakarta.validation.constraints.NotBlank String code) {}
}
