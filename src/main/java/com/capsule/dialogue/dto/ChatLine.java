package com.capsule.dialogue.dto;

/**
 * LLM에 넘기는 대화 한 줄. sender: USER · CHARACTER
 *
 * @param aside 메이트 답장의 대사 밖 칸(표정 · 지문 줄, 예전 답은 속 · 행동 · 표정). 다음 턴 프롬프트에 넣는다. 요약 · 결정 모델에는 content만. 없으면 null
 */
public record ChatLine(String sender, String content, String aside) {

    public ChatLine(String sender, String content) {
        this(sender, content, null);
    }
}
