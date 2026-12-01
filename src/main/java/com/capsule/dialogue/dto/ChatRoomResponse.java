package com.capsule.dialogue.dto;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** api.md 32 대화방 기록 (최신순) */
public record ChatRoomResponse(List<Message> messages, String nextCursor) {

    /**
     * @param messageId 55로 지울 때 쓰는 id (2026-12-01)
     * @param sender USER · MATE
     * @param trigger 메이트가 먼저 한 말이면 GREETING · IDLE · AWAY · AWAY_2 · RETURN, 보통 말 · 답장은 null (2026-12-01)
     * @param narration 메이트 답장의 지문 (20 narration과 같음). 사용자 말 · 지문 없는 답장은 null
     * @param inputType TEXT · QUICK · VOICE. 사용자 말에만 (메이트 답장 · 2026-11-23 전 말은 null)
     * @param rating UP · DOWN. 메이트 답장에 내가 남긴 평가(40). 사용자 말은 늘 null
     */
    public record Message(
            long messageId,
            UUID requestId,
            String sender,
            String trigger,
            String content,
            String narration,
            String inputType,
            String rating,
            Instant createdAt,
            long connectionId) {}
}
