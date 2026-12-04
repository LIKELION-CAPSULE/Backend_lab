package com.capsule.dialogue.service;

/**
 * 메이트 LLM 파이프라인의 버전 (ADR 0048). 답의 글을 바꾸는 것이 바뀌면 올린다:
 * 프롬프트 파일(prompts/*.md) · 상황 카드 조립(MateScene · ReactionWriter.card) · 답 형식 · 히스토리 규칙(PromptVars) ·
 * 캐릭터 템플릿 구조(profile.yml의 칸이 늘거나 줄 때) · 기억 고르기 · 모델 설정. 캐릭터 문구만 바뀌면(bible · 대사 · 소재) 그 파일의
 * version만 올린다.
 *
 * <p>올릴 때 같이: docs/pipeline/CHANGELOG.md에 한 줄 + `scripts/quality.sh`로 두 메이트를 돌려 점수를 적는다
 * (품질 실행 이름과 결과 파일 docs/pipeline/quality/&lt;버전&gt;/에 이 값이 들어간다).
 */
public final class PipelineVersion {
    private PipelineVersion() {}

    public static final String CURRENT = "v11";

    /** 한 줄 설명 (품질 보고서 · CHANGELOG의 제목) */
    public static final String NOTE =
            "기억에 시간: 카드의 기억 줄에 알게 된 때, 기억 판단에 오늘 날짜 · 기억마다 날짜, 새 기억도 확신 문턱, 회고 삭제. '대하는 법' 칸은 tone 있는 장면만";
}
