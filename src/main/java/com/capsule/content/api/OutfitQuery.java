package com.capsule.content.api;

import com.capsule.content.api.ContentTypes.OutfitInfo;
import java.util.List;
import java.util.Optional;

/** 메이트 의상 (api.md 16 · 17 · 50, ADR 0041). session의 연결 시작 · 이어하기와 dialogue의 에피소드 목록이 쓴다 */
public interface OutfitQuery {

    /** 이 메이트의 활성 의상, 정렬 순서. 없으면 빈 목록 */
    List<OutfitInfo> outfits(long mateId);

    /** code의 활성 의상. code가 null이거나 없으면 빈 값 */
    default Optional<OutfitInfo> find(long mateId, String code) {
        if (code == null) return Optional.empty();
        return outfits(mateId).stream().filter(o -> o.code().equals(code)).findFirst();
    }
}
