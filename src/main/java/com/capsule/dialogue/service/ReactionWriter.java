package com.capsule.dialogue.service;

import com.capsule.common.settings.RuntimeSettings;
import com.capsule.content.api.ContentTypes.CharacterInfo;
import com.capsule.dialogue.client.Llm;
import com.capsule.dialogue.client.LlmGateway;
import com.capsule.dialogue.config.DialogueProperties;
import com.capsule.dialogue.domain.PromptKey;
import com.capsule.dialogue.domain.PromptVersion;
import com.capsule.dialogue.dto.CharacterContent;
import com.capsule.dialogue.dto.ChatLine;
import com.capsule.dialogue.dto.LlmContext;
import com.capsule.dialogue.dto.LlmPurpose;
import com.capsule.dialogue.dto.ReactionLine;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * 상태 반응 대사(명세 19)를 LLM으로 쓴다. 상태 변화(자리 비움 · 복귀 · 말 걸기)는 LLM이 대사와 표정을 같이 고른다
 * (어떤 trigger를 LLM으로 할지는 reaction-llm-triggers, ADR 0022 결정 18).
 * 메이트(에피소드가 있는 설정)만: 답장(20)과 같은 고정 블록(mate.system, 캐시를 같이 씀) + 반응 카드(지난 만남 · 이번 말) + 최근 대화 +
 * "(방금 일어난 일)" 한 줄. 반응 카드에 따로 넣는 말투 예시는 없다 (ADR 0047: 앞 반응 대사는 이제 대화에 남는다). 대화 예시는 고정 블록의
 * 한 벌뿐이라 답장과 같다 (ADR 0055).
 * 설정이 없는 캐릭터는 LLM 없이 미리 쓴 대사 (공통 reaction.system 프롬프트는 2026-11-30에 지움, ADR 0051).
 * 시간 제한(llm-budget)은 부르는 쪽이 지킨다: 실험실은 늦어도 끝까지 받아서 실제 지연을 본다.
 */
@Component
@RequiredArgsConstructor
public class ReactionWriter {

    private final LlmGateway llm;
    private final PromptService prompts;
    private final FixedLines fixed;
    private final RuntimeSettings<DialogueProperties> props;

    private final CharacterContents contents;
    private final EpisodeService episodes;

    /** 이 캐릭터의 이 trigger를 LLM으로 쓰는지: 설정(reaction-llm-triggers)에 있고 메이트 설정이 있는 캐릭터만 */
    public boolean usesLlm(long characterId, String trigger) {
        return props.current().reactionLlmTriggers() != null
                && props.current().reactionLlmTriggers().contains(trigger)
                && contents.mate(characterId).isPresent();
    }

    /** 이 상황을 한 줄로 ("5분째 돌아오지 않았다"). 반응을 만들 때와 저장할 때(상황 줄) 같은 글 */
    public String situation(long characterId, String trigger, Integer intensity) {
        return fixed.situation(characterId, trigger, intensity, Map.of());
    }

    /**
     * 메이트: 답장과 같은 고정 블록(mate.system: 정체성 · 지금 장면 · 대하는 법 · 규칙 · 답 형식, 같은 캐시) + 반응 카드 + 최근 대화.
     * 표정은 그 캐릭터의 표정 목록에서 (ADR 0047: 전엔 scene.reaction 틀을 따로 조립해 캐시가 두 벌이었고 말투 예시가 남아 있었다).
     * 형식이 틀리면(대사 없음) · 설정이 없는 캐릭터면 예외 → 부르는 쪽이 미리 쓴 대사로
     */
    public ReactionLine generate(
            CharacterInfo character,
            String trigger,
            Integer intensity,
            int stage,
            String nickname,
            String summary,
            List<ChatLine> recent,
            Map<String, Long> pinned,
            LlmContext ctx) {
        return generate(character, trigger, intensity, stage, nickname, summary, recent, pinned, ctx, List.of());
    }

    /** @param facts 이번 턴 사실 줄 (v10 정책: 말 걸기의 넘겨진 질문 · 장면 소재 · 꺼내 둔 얘기). 실험실은 빈 목록 */
    public ReactionLine generate(
            CharacterInfo character,
            String trigger,
            Integer intensity,
            int stage,
            String nickname,
            String summary,
            List<ChatLine> recent,
            Map<String, Long> pinned,
            LlmContext ctx,
            List<String> facts) {
        CharacterContent base = contents.mate(character.id())
                .orElseThrow(() -> new IllegalStateException("에피소드 설정이 없는 캐릭터 " + character.id() + ": 미리 쓴 대사로"));
        // 답장과 같은 장면: 이 연결에서 처음 정한 에피소드 (다음 접속에서 바뀜). 실험실(연결 없음)은 친밀도로 열린 것 중 마지막
        String episode = ctx.userId() == null || ctx.sessionId() == null
                ? base.episodeFor(stage, null)
                : episodes.forConnection(ctx.sessionId(), ctx.userId(), character.id(), stage);
        CharacterContent c = base.at(episode);
        PromptVersion system = prompts.resolve(PromptKey.MATE_SYSTEM, c.characterId(), pinned);
        String situation = fixed.situation(c.characterId(), trigger, intensity, pinned);
        // 방금 나눈 대화는 답장처럼 메시지로, 일어난 일은 사용자 차례로 ("상태가 바뀌었다"만 주면 외모가 바뀐 걸로 읽었다).
        // 상황 카드도 답장처럼 그 차례 앞에 (시스템 블록은 고정 블록 하나라 답장과 캐시를 같이 쓴다)
        // recent는 이번 연결 대화 전부일 수 있다: 창(reaction-context-lines)은 여기서 자른다 (연결 처음부터인지 알아야 "(연결됨)"을 둔다)
        List<Llm.ChatTurn> messages =
                new ArrayList<>(PromptVars.turns(recent, props.current().reactionContextLines()));
        // 말 걸기는 정책이 '먼저 행동'으로 정한 사실 줄(지금 하는 일 · 넘겨진 질문 · 꺼내 둔 얘기)을 준다 (v10, ADR 0057). 지시 줄은 없다
        String card = card(nickname, summary, facts);
        messages.add(new Llm.ChatTurn("user", card + "\n\n" + PromptVars.SITUATION_PREFIX + situation + ")"));
        Llm.Result r = llm.complete(
                LlmPurpose.REACTION,
                List.of(new Llm.SystemBlock(
                        PromptService.render(system.getBody(), MateScene.systemVars(c, stage)), true)),
                messages,
                ctx.withPrompts(List.of(system.getId())),
                null,
                MateScene.schema(c, true)); // 답장과 같은 구조화 출력 (ADR 0050). 반응은 늘 지문까지 (ADR 0053)
        // 답장처럼 표정 · 지문 · 말로 쓴다 (2026-11-29): 지문은 대사 위에, 고른 표정이 목록 안이면 그대로
        MateScene.Reply mate = MateScene.reply(r);
        if (mate.line().isBlank()) throw new IllegalStateException("메이트 반응에 대사가 없음: " + r.text()); // 부르는 쪽이 미리 쓴 대사로
        // 답장과 같은 규칙: 표정 줄이 없거나 목록 밖이면 null (결정 모델로 다시 고르지 않는다, 명세 19 · 20)
        return new ReactionLine(mate.line(), MateScene.expression(c, mate.emotion()), mate.narration(), mate.voice());
    }

    /**
     * 상태 반응의 상황 카드 (답장 카드와 같은 칸 이름). 지난 만남이 있으면 다시 만난 사이처럼.
     * 말투 예시 · 피할 말버릇 · 길이 · 태도 지시는 넣지 않는다 (ADR 0047 · 0053): 앞 반응 대사가 대화에 남아 모델이 이미 본다
     *
     * @param facts 이번 턴 사실 줄 (v10). "이번 말: …" 지시 줄은 뺐다 (ADR 0057)
     */
    public static String card(String nickname, String summary, List<String> facts) {
        List<String> L = new ArrayList<>();
        L.add("<상황>");
        L.add("상대: " + PromptVars.name(nickname));
        if (summary != null && !summary.isBlank()) L.add(MateScene.PAST + summary);
        L.add("\"(방금 일어난 일)\"은 네가 화면 너머로 본 일이다. 자리를 비운 일이면 상대는 아직 돌아오지 않았다.");
        L.addAll(facts);
        L.add("</상황>");
        return String.join("\n", L);
    }
}
