package com.capsule.dialogue.dto;

import com.capsule.content.api.ContentTypes.ExpressionRef;
import com.capsule.content.api.ContentTypes.MotionRef;

/**
 * 이벤트 반응 캐릭터 한 명분. emotion은 LLM이 정하고, 고정 대사(fallback)면 null.
 * narration은 대사 위 지문 (20 narration과 같음, 2026-11-29). 미리 쓴 대사 · 메이트가 아니면 null
 */
public record ReactionCharacter(
        long characterId,
        String content,
        String narration,
        String emotion,
        MotionRef motion,
        ExpressionRef expression,
        boolean fallback,
        String audioBase64) {}
