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
        String episode) {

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
        this(character, nickname, stage, summary, history, userMessage, pinnedPrompts, notes, null);
    }

    /**
     * 캐릭터가 사용자에 대해 기억하는 것 한 줄 (ADR 0037). 메이트 구조는 이번 말에 맞는 것만 골라 넣는다 (MateScene.recall).
     *
     * @param kind PROFILE(늘 넣음) · EVENT(keys가 사용자 말에 있을 때만) · THREAD(연결 첫 대화 · keys가 걸릴 때)
     * @param importance 1(사소) ~ 3(잊으면 서운할 것)
     */
    public record Note(String kind, String content, List<String> keys, int importance) {
        public static Note profile(String content) {
            return new Note("PROFILE", content, List.of(), 2);
        }
    }
}
