package com.capsule.dialogue.service;

import com.capsule.common.error.ApiException;
import com.capsule.common.error.CommonErrorCode;
import com.capsule.content.api.ContentTypes.MateInfo;
import com.capsule.content.api.MateQuery;
import com.capsule.dialogue.domain.ChatMessage;
import com.capsule.dialogue.domain.DialogueErrorCode;
import com.capsule.dialogue.dto.ChatRoomResponse;
import com.capsule.dialogue.repository.CharacterMemoryRepository;
import com.capsule.dialogue.repository.ChatMessageRepository;
import com.capsule.dialogue.repository.ConversationRecapRepository;
import com.capsule.dialogue.repository.ConversationRepository;
import com.capsule.user.api.ActiveSessionLookup;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 대화방 = 사용자 × 메이트 하나 (conversations). 연결이 끝나도 메시지가 남는다 (api.md 32 · 31, 2026-11-23) */
@Service
@Transactional(readOnly = true)
@RequiredArgsConstructor
public class ChatRoomService {

    static final int DEFAULT_SIZE = 20;
    static final int MAX_SIZE = 50;

    private final MateQuery mates;
    private final ConversationRepository conversations;
    private final ChatMessageRepository messages;
    private final ConversationRecapRepository recaps;
    private final org.springframework.context.ApplicationEventPublisher publisher;
    private final CharacterMemoryRepository characterMemories;
    private final ActiveSessionLookup activeSessions;
    private final PolicyService policy;
    private final Clock clock;

    /** 32. cursor = 앞 페이지 마지막 메시지 id. 하나 더 읽어서 다음 페이지가 있는지 본다 */
    public ChatRoomResponse page(long userId, long mateId, String cursor, Integer size) {
        mates.find(mateId)
                .filter(MateInfo::active)
                .orElseThrow(() -> new ApiException(DialogueErrorCode.MATE_NOT_FOUND));
        int n = size == null ? DEFAULT_SIZE : size;
        if (n < 1 || n > MAX_SIZE) throw new ApiException(CommonErrorCode.INVALID_REQUEST);
        long before = before(cursor);
        List<ChatMessage> rows = conversations
                .findByUserIdAndCharacterId(userId, mateId)
                .map(c -> messages.findPage(c.getId(), before, PageRequest.of(0, n + 1)))
                .orElse(List.of());
        boolean more = rows.size() > n;
        List<ChatMessage> shown = more ? rows.subList(0, n) : rows;
        return new ChatRoomResponse(
                shown.stream().map(ChatRoomService::view).toList(),
                more ? String.valueOf(shown.getLast().getId()) : null);
    }

    /** 31 hasConversation: 이 메이트와 답장까지 받은 대화가 하나라도 있는지 */
    public boolean hasConversation(long userId, long mateId) {
        return conversations
                .findByUserIdAndCharacterId(userId, mateId)
                .map(c -> messages.existsByConversationIdAndSenderAndHiddenAtIsNullAndReactionIsNull(
                        c.getId(), ChatMessage.CHARACTER))
                .orElse(false);
    }

    /**
     * 47 대화 초기화: 이 메이트와의 대화를 처음부터. 메시지는 가리고(지우지 않음), 지난 대화 카드와 메이트가 기억한 사실은 지운다.
     * 친밀도 · 호감도 · 해금 · 크레딧 · 안전 정지는 그대로. 연결 중이면 그 연결의 대화 상태도 비워 다음 답장이 이전 대화 없이 나간다
     * (장면은 그대로, 2026-12-02 프론트 요청 · 옛: 409). 답장을 만드는 중에 겹치면 그 한 줄은 남는다 (프론트가 그동안 버튼을 막음)
     */
    // TODO(judgment): J-19 SCR-36 '초기화'가 사용자 버튼인지 안전 제재 단계인지 (명세 47). 제재로 정해지면 SafetyGuard에서 이걸 부른다
    @Transactional
    public void reset(long userId, long mateId) {
        mates.find(mateId)
                .filter(MateInfo::active)
                .orElseThrow(() -> new ApiException(DialogueErrorCode.MATE_NOT_FOUND));
        conversations.findByUserIdAndCharacterId(userId, mateId).ifPresent(c -> {
            messages.hideAll(c.getId(), Instant.now(clock));
            recaps.deleteByConversationId(c.getId());
        });
        characterMemories.deleteByUserIdAndCharacterId(userId, mateId);
        activeSessions
                .find(userId)
                .filter(a -> a.mateId() == mateId)
                .ifPresent(a -> policy.resetConversation(a.connectionId()));
    }

    /**
     * 55 메시지 지우기: 그 한 줄만 가린다(hidden_at, 41 · 47과 같음). 32 · 다음 답장의 이전 대화 · 흐름 카드에서 빠진다.
     * 이미 가린 줄도 204. 정리된 기억은 그대로 (지우려면 47)
     */
    @Transactional
    public void delete(long userId, long mateId, long messageId) {
        ChatMessage m = conversations
                .findByUserIdAndCharacterId(userId, mateId)
                .flatMap(c -> messages.findByIdAndConversationId(messageId, c.getId()))
                .orElseThrow(() -> new ApiException(DialogueErrorCode.MESSAGE_NOT_FOUND));
        Instant now = Instant.now(clock);
        if (!m.hidden()) // 같은 메시지를 다시 지우면(204 그대로) 두 번 세지 않는다
        publisher.publishEvent(
                    new com.capsule.dialogue.api.DialogueEvents.MessageDeleted(userId, mateId, now)); // ADR 0056
        m.hide(now);
    }

    private static long before(String cursor) {
        if (cursor == null || cursor.isBlank()) return Long.MAX_VALUE;
        try {
            long id = Long.parseLong(cursor);
            if (id < 1) throw new NumberFormatException();
            return id;
        } catch (NumberFormatException e) {
            throw new ApiException(CommonErrorCode.INVALID_REQUEST);
        }
    }

    private static ChatRoomResponse.Message view(ChatMessage m) {
        // DB 값 CHARACTER는 화면 용어로 MATE (명세 32)
        String sender = ChatMessage.USER.equals(m.getSender()) ? "USER" : "MATE";
        // inputType은 사용자 말에만, rating은 답장에만 (2026-11-23)
        return new ChatRoomResponse.Message(
                m.getId(),
                m.getRequestId(),
                sender,
                m.getReaction(),
                m.getContent(),
                MateScene.narration(m.getAside()),
                m.getInputType(),
                m.getRating(),
                m.getCreatedAt(),
                m.getSessionId());
    }
}
