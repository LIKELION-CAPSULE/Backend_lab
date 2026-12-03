package com.capsule.session.dto;

/**
 * 16 장면 도입 나레이션 (2026-12-03). 이 사용자가 이 메이트의 이 장면으로 처음 연결할 때만 있고, 그 밖에는 응답 칸이 null.
 * 프론트가 첫마디 전에 검은 화면에 문단마다 타이핑으로 보여 준다. 음성 없음
 *
 * @param text 나레이션 전체. 문단은 빈 줄(\n\n)
 */
public record IntroView(String text) {

    /** 글이 없으면 null (응답 칸이 null) */
    public static IntroView of(String text) {
        return text == null || text.isBlank() ? null : new IntroView(text);
    }
}
