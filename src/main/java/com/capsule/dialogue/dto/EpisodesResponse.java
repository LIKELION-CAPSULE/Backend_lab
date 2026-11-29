package com.capsule.dialogue.dto;

import java.util.List;

/**
 * 50 · 51 에피소드 목록 (ADR 0039). 친밀도 단계로 열리고, 다 열리면 고를 수 있다
 *
 * @param current 다음 연결에서 쓸 장면 코드 (에피소드가 없는 메이트면 null)
 * @param selectable 고를 수 있는지 (에피소드가 다 열렸을 때만)
 * @param stage 지금 친밀도 단계
 */
public record EpisodesResponse(String current, boolean selectable, int stage, List<Item> episodes) {

    /** @param unlockStage 이 친밀도 단계부터 열림 */
    public record Item(String code, String title, int unlockStage, boolean unlocked) {}

    /** 51 요청 본문 */
    public record ChooseRequest(
            @jakarta.validation.constraints.NotBlank String code) {}
}
