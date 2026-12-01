package com.capsule.dialogue.config;

import java.time.Duration;
import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 대화 기능 설정. 옛 구조의 칸(chat-pipeline · emotions · 점수표 · 말의 종류 확신도 · 답 길이 문장 수 · fact-pick-wait)은
 * 2026-11-30에 지웠다 (ADR 0051). 실험실에 저장돼 있던 그 칸은 RuntimeSettings가 경고하고 무시한다
 *
 * @param reactionLlmTriggers 상태 반응(19)을 LLM으로 만들 trigger. 나머지는 고정 대사 (J-04)
 * @param signalMinConfidence 결정 모델(기억 정리의 고치기 · 지우기)이 이보다 낮은 확신도면 따르지 않음 (ADR 0047)
 * @param reactionContextLines 상태 반응 LLM에 같이 넣을 이번 세션 최근 대화 수
 * @param memoryMax 캐릭터가 아는 사실 최대 개수
 * @param recapMax 지난 세션 흐름 카드 최대 장수
 * @param memoryAsync 기억 정리를 답장 뒤 따로 돌릴지 (false면 요청 안에서 바로)
 * @param memoryEnabled 매 턴 아는 사실을 정리할지. 끄면 새 기억을 만들지 않는다 (호출 비용 0, PM이 데모데이 뒤로 미룰 때)
 * @param llmBudget 명세 19·20·22: 이 안에 LLM이 못 만들면 고정 대사. 실험실은 넘었는지 표시만
 * @param inFlightWait · inFlightPoll 같은 requestId가 처리 중이면 기다리는 한도와 확인 간격 (명세 20)
 * @param messageLimit · messageLimitWindow 사용자 한 명이 window 안에 보낼 수 있는 메시지 수 (명세 20, 넘으면 429)
 * @param awayIntensityMax 상태 반응 AWAY intensity의 최대 (명세 19)
 * @param historyLines 답장 LLM에 넘길 이번 세션 대화 수 (J-05, 메이트는 최소 MateScene.HISTORY)
 * @param signalContextLines 결정 모델(기억 정리)에 같이 보여 줄 앞 대화 수 (J-05)
 * @param contentCacheTtl DB 캐릭터 설정을 들고 있는 시간 (실험실에서 고치면 바로 비움)
 * @param contentMaxCursors 순서대로 돌려 쓰는 상황 대사 자리를 몇 개까지 들고 있을지 (넘으면 오래된 것부터 버림)
 */
@ConfigurationProperties("capsule.dialogue")
public record DialogueProperties(
        List<String> reactionLlmTriggers,
        double signalMinConfidence,
        int reactionContextLines,
        int memoryMax,
        int recapMax,
        boolean memoryAsync,
        boolean memoryEnabled,
        boolean replyCandidates,
        Duration llmBudget,
        Duration inFlightWait,
        Duration inFlightPoll,
        int messageLimit,
        Duration messageLimitWindow,
        int awayIntensityMax,
        int historyLines,
        int signalContextLines,
        Duration contentCacheTtl,
        int contentMaxCursors) {

    /**
     * 캐릭터 설정의 옛 점수표 칸(CharacterContent.scores · character_scores)의 행 모양. 점수를 매기는 코드는 없다 (ADR 0051)
     *
     * @param points 더할 점수 (lossPercent가 있으면 최소 감점)
     * @param lossPercent 0보다 크면 지금 값의 이 %를 깎는다
     * @param oncePerSession 세션당 1번만 점수
     * @param repeatPoints 같은 세션에서 또 나오면 이 점수 (null이면 points)
     */
    public record ScoreRule(int points, int lossPercent, boolean oncePerSession, Integer repeatPoints) {}
}
