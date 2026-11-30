package com.capsule.dialogue.service;

import com.capsule.dialogue.dto.ChatInput;
import com.capsule.dialogue.dto.ChatOutcome;
import com.capsule.dialogue.dto.LlmContext;
import java.util.function.Consumer;

/**
 * 메시지 답장(명세 20)을 만드는 방법. 구현은 SceneChatPipeline 하나다 (SIMPLE은 2026-11-30에 지움, ADR 0051).
 * 서비스와 실험실이 같은 구현을 부른다 (실험실에서 본 품질 = 서비스 품질).
 * 실패하면 예외를 던진다 (서비스는 대체 대사로, 실험실은 오류를 보여 줌). 시간 제한은 부르는 쪽이 지킨다.
 */
public interface ChatPipeline {

    /** DB 캐릭터 설정(에피소드가 있는 메이트)의 고정 블록 + 상황 카드 (ADR 0037). llm_lab_sessions.pipeline · llm_eval_runs.pipeline 값 */
    String SCENE = "SCENE";

    String name();

    default ChatOutcome reply(ChatInput in, LlmContext ctx) {
        return reply(in, ctx, null);
    }

    /** @param onText null이 아니면 답장 LLM을 스트리밍으로 부르며 지금까지 받은 원문(JSON 그대로)을 넘긴다 (명세 28) */
    ChatOutcome reply(ChatInput in, LlmContext ctx, Consumer<String> onText);
}
