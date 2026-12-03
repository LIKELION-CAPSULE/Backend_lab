package com.capsule.dialogue.dto;

import com.capsule.content.api.ContentTypes.ExpressionRef;
import com.capsule.content.api.ContentTypes.MotionRef;
import com.capsule.credit.api.CreditTypes.Credits;
import com.capsule.relation.api.RelationTypes.AffinityChange;
import java.util.List;
import java.util.UUID;

/**
 * 메시지 답장 (명세 20). 요청에서 고른 캐릭터 1명분. content ~ audioBase64는 19번 characters[] 한 칸과 같은 모양.
 * emotion은 LLM이 정하고, 고정 대사(fallback)·재전송이면 null
 *
 * @param lines 문장마다 표정 (2026-12-01). emotion · expression은 첫 문장 것. 대체 대사 · 안전 경고 · 재전송은 content 한 줄에 표정 null
 * @param narration 대사 위에 보이는 지문 (메이트 답, 2026-11-29). 캐릭터 모습 · 표정 · 배경 · 의상은 화면이 보여 주므로 쓰지 않는다.
 *     지문 턴(MateScene.narrate)이 아니거나 없으면 null
 * @param mode 이 답장에 쓴 대화 모드 (2026-11-23)
 * @param charged 이번에 깎인 크레딧 (기본 0 · 고급 30). fallback · 안전 경고 턴은 0
 * @param credits 차감 뒤 크레딧 (33 Credits). 기본 모드는 크레딧을 보지 않으므로 null
 * @param safety 안전 경고 턴이면 WARNING, 아니면 null
 * @param background 늘 null: 배경은 연결 시작(16)에서 정한 장면 배경 그대로이고 답장으로 바꾸지 않는다 (ADR 0041 · 0051). 프론트 계약이라 칸은 둔다
 * @param voice 이번 턴에 음성을 보냈는지 (28 '음성', ADR 0034). 20 · 재전송은 false
 */
public record MessageResponse(
        UUID requestId,
        long characterId,
        /** 이번 사용자 말의 chat_messages.id (32 messageId, 55로 지울 때 씀, 2026-12-01). 재전송이어도 같은 값 */
        Long userMessageId,
        /** 이번 메이트 답장의 chat_messages.id (대체 대사 · 안전 경고 답장도 저장되므로 있음, 2026-12-01) */
        Long replyMessageId,
        String content,
        String narration,
        String emotion,
        MotionRef motion,
        ExpressionRef expression,
        List<Line> lines,
        AffinityChange affinity,
        boolean fallback,
        String audioBase64,
        ChatMode mode,
        int charged,
        Credits credits,
        String safety,
        Background background,
        boolean voice) {

    public static final String SAFETY_WARNING = "WARNING";

    /** 한 문장과 그 표정 (명세 20 lines). 표정이 없으면 emotion · expression null (앞 표정 그대로) */
    public record Line(String content, String emotion, ExpressionRef expression) {}

    /** 바뀐 배경 (명세 20 '배경'). imageUrl은 CDN 주소를 붙인 값 */
    public record Background(String code, String name, String imageUrl) {}
}
