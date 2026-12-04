package com.capsule.dialogue.dto;

import com.capsule.content.api.ContentTypes.CharacterInfo;
import java.util.List;
import java.util.Map;

/**
 * 답장 파이프라인 입력. 메시지 전송(20)은 DB 값으로, 실험실은 LabConfig로 채운다. 파이프라인은 둘을 구분하지 않는다.
 * 기억은 세 겹 (ADR 0022): notes(아는 사실 · 기억) · summary(지난 연결 흐름 카드) · history(이번 연결 원문)
 *
 * @param stage 친밀도 단계 (1~5, ADR 0039)
 * @param summary 지난 연결 흐름 카드들을 줄마다 (오래된 것부터). 없으면 null
 * @param history 이번 연결의 앞선 메시지 (이번 userMessage는 빠짐)
 * @param pinnedPrompts 실험실에서 고정한 프롬프트 버전 (키 → id). 서비스는 빈 값
 * @param notes 기억 후보 전부 (종류 · 키워드가 붙은 사실). 이번 말에 맞는 것만 MateScene.recall이 고른다
 * @param episode 이번 답장의 에피소드 코드 그대로 (서비스 = 이 연결에 고정한 장면 EpisodeService.forConnection, 실험실 = 고른 값).
 *     null이면 친밀도로 열린 마지막 장면
 */
public record ChatInput(
        CharacterInfo character,
        String nickname,
        int stage,
        String summary,
        List<ChatLine> history,
        String userMessage,
        Map<String, Long> pinnedPrompts,
        List<Note> notes,
        String episode,
        Policy policy) {

    public ChatInput {
        policy = policy == null ? Policy.NONE : policy;
    }

    /** 정책 없이 (실험실 · 테스트: 카드에 사실 줄이 없고 후보 검사는 지친 낱말 · 질문 상태를 모른다) */
    public ChatInput(
            CharacterInfo character,
            String nickname,
            int stage,
            String summary,
            List<ChatLine> history,
            String userMessage,
            Map<String, Long> pinnedPrompts,
            List<Note> notes,
            String episode) {
        this(character, nickname, stage, summary, history, userMessage, pinnedPrompts, notes, episode, null);
    }

    /** 에피소드를 고르지 않고 */
    public ChatInput(
            CharacterInfo character,
            String nickname,
            int stage,
            String summary,
            List<ChatLine> history,
            String userMessage,
            Map<String, Long> pinnedPrompts,
            List<Note> notes) {
        this(character, nickname, stage, summary, history, userMessage, pinnedPrompts, notes, null, null);
    }

    /**
     * 이번 턴의 정책 결과 (파이프라인 v10, ADR 0057). 카드 끝에 붙는 사실 줄과 후보 검사에 필요한 것.
     *
     * @param facts 카드 끝 사실 줄 (넘겨진 질문 · 먼저 건 말 · 꺼내 둔 얘기 · 방금 생긴 일 · 지금 하는 일)
     * @param move 코드 · 결정 모델이 정한 이번 행동 (모델에는 안 간다. 후보 검사의 '행동 밖 질문'에만)
     * @param state 검사가 읽는 상태 (지친 낱말 · 마지막 질문 · 마지막 메이트 말)
     * @param userWords 상대가 꺼낸 낱말 (말버릇 검사에서 뺀다)
     * @param userAsked 상대가 물었는지 (묻지 않았는데 조언으로 끝나면 벌점)
     * @param banmal 반말 캐릭터인지 (존댓말 문장은 탈락)
     */
    public record Policy(
            List<String> facts,
            String move,
            PolicyState state,
            List<String> userWords,
            boolean userAsked,
            boolean banmal) {
        public static final Policy NONE = new Policy(List.of(), "follow", null, List.of(), false, true);

        public boolean present() {
            return state != null;
        }
    }

    /**
     * 캐릭터가 사용자에 대해 기억하는 것 한 줄 (ADR 0037). 메이트 구조는 이번 말에 맞는 것만 골라 넣는다 (MateScene.recall).
     *
     * @param kind PROFILE(늘 넣음) · EVENT(keys가 사용자 말에 있을 때만) · THREAD(연결 첫 대화 · keys가 걸릴 때)
     * @param importance 1(사소) ~ 3(잊으면 서운할 것)
     * @param when 언제 알게 된 일인지 사람 말로 ("어제" · "지난주"). 카드 줄 끝에 붙는다. 없으면 null (PROFILE · 날짜가 글에 있는 기억)
     */
    public record Note(String kind, String content, List<String> keys, int importance, String when) {
        public Note(String kind, String content, List<String> keys, int importance) {
            this(kind, content, keys, importance, null);
        }

        public static Note profile(String content) {
            return new Note("PROFILE", content, List.of(), 2);
        }
    }
}
