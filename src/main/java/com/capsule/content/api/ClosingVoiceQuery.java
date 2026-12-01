package com.capsule.content.api;

import java.util.Optional;

/** 마무리 한마디 음성 (api.md 22 '한마디 음성', 2026-12-01). session의 연결 기록(22 · 23)이 쓴다 */
public interface ClosingVoiceQuery {

    /**
     * 이 메이트의 이 문장을 미리 녹음한 음성 파일 URL. 문장이 표(closing-voices.yml)와 글자 그대로 같을 때만,
     * 아니면(닉네임이 든 문장 · 공통 대체 문구 · 고친 문장 · 녹음 전) 빈 값
     */
    Optional<String> audioUrl(long mateId, String line);
}
