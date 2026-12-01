package com.capsule.relation.api;

import com.capsule.relation.api.RelationTypes.IntimacyNow;
import com.capsule.relation.api.RelationTypes.IntimacySettlement;
import com.capsule.relation.api.RelationTypes.RelationView;
import java.time.Instant;
import java.util.Map;
import java.util.Set;

public interface RelationQuery {

    RelationView view(long userId, long characterId);

    /** 지금 친밀도 단계 1~5. 안 만났으면 1 (api.md 16 relation) */
    int stage(long userId, long characterId);

    /** 끝난 연결의 친밀도 정산을 다시 읽는다 (연결 끊기 재호출 · 연결 기록, api.md 22 · 23). 정산이 없으면 지금 단계로 0초 */
    IntimacySettlement intimacyOf(long userId, long characterId, long connectionId);

    /** 지금 친밀도: 단계 · 누적 인정 시간 · 다음 단계까지 남은 시간 (내 메이트, api.md 37). 안 만났으면 1단계 · 0초 */
    IntimacyNow intimacyNow(long userId, long characterId);

    /**
     * 연결 중 미리보기 (api.md 21 stageUp, 2026-11-24 확장): 이 연결의 연결 시간(2026-12-01, 옛: 함께한 시간)을 지금 끊는다면 몇 단계가 되는지.
     * 22 정산과 같은 규칙(하루 2시간 · 그날 대화가 없으면 절반)으로 계산만 하고 저장하지 않는다. 안 만났으면 1단계부터
     */
    int previewStage(long userId, long characterId, Instant at, int connectedSeconds);

    /** 이 사용자에게 열린 해금 콘텐츠 id 전부 (user_unlocked_contents, 내 메이트 api.md 37 unlocks[].unlocked) */
    Set<Long> unlockedContentIds(long userId);

    /**
     * 친밀도 단계마다 처음 닿은 시각 (api.md 50 unlockedAt, 2026-11-29). 1단계는 처음 만난 때, 2단계부터는 그 단계로 오른 첫 정산.
     * 아직 안 닿은 단계 · 만난 적 없으면 그 단계가 빠진다
     */
    Map<Integer, Instant> stageReachedAt(long userId, long characterId);
}
