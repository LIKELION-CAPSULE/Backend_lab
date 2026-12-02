package com.capsule.dialogue.dto;

import java.util.List;
import java.util.Map;

/**
 * 실험 조건. 실험 대화방·평가 실행·한 번 실행(playground)이 같이 쓴다. null인 칸은 설정(capsule.llm)과 기본값.
 *
 * @param nickname · relationLevel · summary · facts 실제 API에서 DB가 채우는 값(닉네임·친밀도 단계 1~5·지난 연결 흐름·
 *     캐릭터가 아는 사실)을 대신한다. 옛 칸 memories(일정)는 저장된 실험 조건에 남아 있어도 무시한다
 * @param episode 지금 장면으로 둘 에피소드 코드 (없으면 친밀도 단계로 열린 것 중 마지막). 품질 테스트가 에피소드마다 돌릴 때
 * @param pinnedPrompts 프롬프트 키 → 고정할 prompt_versions.id. ACTIVE가 아닌 DRAFT를 켜기 전에 시험할 때
 * @param affinity 실험 대화방의 시작 호감도 0~100. 없으면 50 (이 칸 전에 저장한 방도 50)
 */
public record LabConfig(
        String nickname,
        Integer relationLevel,
        String summary,
        String provider,
        String model,
        Double temperature,
        Integer maxTokens,
        Map<String, Long> pinnedPrompts,
        List<String> facts,
        String episode,
        Integer affinity) {

    public static final LabConfig EMPTY =
            new LabConfig(null, null, null, null, null, null, null, null, null, null, null);

    public List<String> factsOrEmpty() {
        return facts == null ? List.of() : facts;
    }

    public String nicknameOrDefault() {
        return nickname == null || nickname.isBlank() ? "테스터" : nickname;
    }

    public int relationLevelOrDefault() {
        return relationLevel == null ? 1 : relationLevel;
    }

    public int affinityOrDefault() {
        return affinity == null ? 50 : Math.clamp(affinity, 0, 100);
    }

    public Map<String, Long> pinnedOrEmpty() {
        return pinnedPrompts == null ? Map.of() : pinnedPrompts;
    }
}
