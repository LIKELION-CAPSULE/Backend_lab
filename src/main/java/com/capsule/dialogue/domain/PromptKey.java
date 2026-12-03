package com.capsule.dialogue.domain;

import java.util.Arrays;

/**
 * prompt_versions.prompt_key. 키마다 classpath:prompts/{key}.{format}을 처음 시작할 때 버전 1(ACTIVE)로 넣는다(PromptSeeder).
 * 옛 키(chat.system · chat.context · reaction.system · closing.system)는 2026-11-30에 지웠다 (ADR 0051). DB에 남은 그 버전 행은 읽지 않는다
 */
public enum PromptKey {
    MATE_SYSTEM(
            "mate.system",
            "md",
            "답장(20) · 상태 반응(19): 에피소드가 있는 메이트의 고정 블록. 정체성·지금 장면·관계·답 형식. 캐시에 올라감 (ADR 0037 · 0047)"),
    FIXED_LINES("fixed.lines", "yml", "LLM 없이 쓰는 대사: 상태 반응(19) 고정 대사·감정, LLM 실패 때 대체 대사(20·22)"),
    SUMMARY_SYSTEM("summary.system", "md", "종료(22): 이번 대화를 지난 요약에 합치기 (J-08)"),
    EVAL_JUDGE("eval.judge", "md", "실험실 평가 심사관 (LLM 채점)");

    private final String key;
    private final String format;
    private final String description;

    PromptKey(String key, String format, String description) {
        this.key = key;
        this.format = format;
        this.description = description;
    }

    public String key() {
        return key;
    }

    public String format() {
        return format;
    }

    public String description() {
        return description;
    }

    public String seedPath() {
        return "prompts/" + key + "." + format;
    }

    public static PromptKey of(String key) {
        return Arrays.stream(values())
                .filter(k -> k.key.equals(key))
                .findFirst()
                .orElseThrow(() -> new IllegalArgumentException("모르는 프롬프트 키: " + key));
    }
}
