package com.capsule.dialogue.service;

import com.capsule.common.settings.RuntimeSettings;
import com.capsule.content.api.ContentTypes.CharacterInfo;
import com.capsule.dialogue.client.Llm;
import com.capsule.dialogue.client.LlmGateway;
import com.capsule.dialogue.client.LlmJson;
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
import java.util.Optional;
import java.util.function.UnaryOperator;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;

/**
 * 상태 반응 대사(명세 19)를 LLM으로 쓴다. 상태 변화(자리 비움 · 복귀 · 말 걸기)는 LLM이 대사와 표정을 같이 고른다
 * (어떤 trigger를 LLM으로 할지는 reaction-llm-triggers, ADR 0022 결정 18).
 * 메이트(에피소드가 있는 설정)는 답장(20)과 같은 고정 블록(mate.system, 캐시를 같이 씀) + 반응 카드(지난 만남 · 이번 말) + 최근 대화 +
 * "(방금 일어난 일)" 한 줄. 말투 예시(few-shot)는 넣지 않는다 (ADR 0042 · 0047: 예시 문장을 따라 했고, 앞 반응 대사는 이제 대화에 남는다).
 * 설정이 없는 캐릭터는 공통 프롬프트(reaction.system).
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

    public boolean usesLlm(String trigger) {
        return props.current().reactionLlmTriggers() != null
                && props.current().reactionLlmTriggers().contains(trigger);
    }

    /** 이 상황을 한 줄로 ("5분째 돌아오지 않았다"). 반응을 만들 때와 저장할 때(상황 줄) 같은 글 */
    public String situation(long characterId, String trigger, Integer intensity) {
        return fixed.situation(characterId, trigger, intensity, Map.of());
    }

    /** 형식이 틀리면(대사 없음) 예외 → 부르는 쪽이 고정 대사로 */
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
        // 에피소드가 있는 캐릭터 설정(메이트)만 장면 반응. 없으면 공통 반응 프롬프트
        Optional<CharacterContent> content = contents.mate(character.id());
        if (content.isPresent()) {
            // 답장과 같은 장면: 이 연결에서 처음 정한 에피소드 (다음 접속에서 바뀜). 실험실(연결 없음)은 친밀도로 열린 것 중 마지막
            CharacterContent base = content.get();
            String episode = ctx.userId() == null || ctx.sessionId() == null
                    ? base.episodeFor(stage, null)
                    : episodes.forConnection(ctx.sessionId(), ctx.userId(), character.id(), stage);
            return scene(base.at(episode), trigger, intensity, stage, nickname, summary, recent, pinned, ctx);
        }
        long id = character.id();
        PromptVersion system = prompts.resolve(PromptKey.REACTION_SYSTEM, id, pinned);
        PromptVersion lines = fixed.version(id, pinned);
        Map<String, String> vars = PromptVars.character(character);
        vars.put("nickname", nickname);
        vars.put("relationLevel", "Lv." + stage); // 프롬프트 변수 이름은 그대로 (바꾸면 프롬프트 새 버전)
        vars.put("summary", PromptVars.orNone(summary, "없음 (처음 만남)"));
        vars.put(
                "recent",
                recent.isEmpty()
                        ? "없음"
                        : PromptVars.transcript(
                                PromptVars.tail(recent, props.current().reactionContextLines()),
                                PromptVars.name(nickname),
                                character.name()));
        vars.put("situation", fixed.situation(id, trigger, intensity, pinned));
        List<String> examples = fixed.examples(id, trigger, intensity, stage, pinned);
        vars.put("examples", examples.isEmpty() ? "없음" : "- " + String.join("\n- ", examples));
        vars.put("emotions", String.join(", ", props.current().emotions()));
        Llm.Result r = llm.complete(
                LlmPurpose.REACTION,
                List.of(new Llm.SystemBlock(PromptService.render(system.getBody(), vars), false)),
                List.of(new Llm.ChatTurn("user", "지금 상황에 맞는 한마디를 해 줘.")),
                ctx.withPrompts(PromptVars.ids(List.of(system, lines))),
                null);
        return parse(r, e -> PromptVars.emotion(e, props.current().emotions()));
    }

    /**
     * 메이트: 답장과 같은 고정 블록(mate.system: 정체성 · 지금 장면 · 대하는 법 · 규칙 · 답 형식, 같은 캐시) + 반응 카드 + 최근 대화.
     * 표정은 그 캐릭터의 표정 목록에서 (ADR 0047: 전엔 scene.reaction 틀을 따로 조립해 캐시가 두 벌이었고 말투 예시가 남아 있었다)
     */
    private ReactionLine scene(
            CharacterContent c,
            String trigger,
            Integer intensity,
            int stage,
            String nickname,
            String summary,
            List<ChatLine> recent,
            Map<String, Long> pinned,
            LlmContext ctx) {
        PromptVersion system = prompts.resolve(PromptKey.MATE_SYSTEM, c.characterId(), pinned);
        String situation = fixed.situation(c.characterId(), trigger, intensity, pinned);
        // 방금 나눈 대화는 답장처럼 메시지로, 일어난 일은 사용자 차례로 ("상태가 바뀌었다"만 주면 외모가 바뀐 걸로 읽었다).
        // 상황 카드도 답장처럼 그 차례 앞에 (시스템 블록은 고정 블록 하나라 답장과 캐시를 같이 쓴다)
        // recent는 이번 연결 대화 전부일 수 있다: 창(reaction-context-lines)은 여기서 자른다 (연결 처음부터인지 알아야 "(연결됨)"을 둔다)
        List<Llm.ChatTurn> messages =
                new ArrayList<>(PromptVars.turns(recent, props.current().reactionContextLines()));
        // 말 걸기는 지금 장면의 소재를 하나 던진다 (할 말이 없을 때, ADR 0042)
        String card = card(nickname, summary, "IDLE".equals(trigger) ? MateScene.idleTalk(c) : null);
        messages.add(new Llm.ChatTurn("user", card + "\n\n(방금 일어난 일: " + situation + ")"));
        Llm.Result r = llm.complete(
                LlmPurpose.REACTION,
                List.of(new Llm.SystemBlock(
                        PromptService.render(system.getBody(), MateScene.systemVars(c, stage)), true)),
                messages,
                ctx.withPrompts(List.of(system.getId())),
                null,
                MateScene.schema(c)); // 답장과 같은 구조화 출력 (ADR 0050)
        // 답장처럼 표정 · 지문 · 말로 쓴다 (2026-11-29): 지문은 대사 위에, 고른 표정이 목록 안이면 그대로
        MateScene.Reply mate = MateScene.reply(r);
        if (mate.line().isBlank()) throw new IllegalStateException("메이트 반응에 대사가 없음: " + r.text()); // 부르는 쪽이 미리 쓴 대사로
        // 답장과 같은 규칙: 표정 줄이 없거나 목록 밖이면 null (결정 모델로 다시 고르지 않는다, 명세 19 · 20)
        return new ReactionLine(mate.line(), MateScene.expression(c, mate.emotion()), mate.narration(), mate.voice());
    }

    /**
     * 상태 반응의 상황 카드 (답장 카드와 같은 칸 이름). 지난 만남이 있으면 다시 만난 사이처럼.
     * 말투 예시 · 피할 말버릇은 넣지 않는다: 앞 반응 대사가 대화에 남아 모델이 이미 본다 (ADR 0047)
     *
     * @param talk 말 걸기에서 메이트가 먼저 꺼낼 얘기 줄(MateScene.idleTalk). 있으면 '이번 말' 줄 대신
     */
    public static String card(String nickname, String summary, String talk) {
        List<String> L = new ArrayList<>();
        L.add("<상황>");
        L.add("상대: " + PromptVars.name(nickname));
        if (summary != null && !summary.isBlank()) L.add("<지난 만남들 (최근 것이 아래)>\n" + summary);
        L.add("\"(방금 일어난 일)\"은 네가 화면 너머로 본 일이다. 자리를 비운 일이면 상대는 아직 돌아오지 않았다.");
        L.add(talk != null ? talk : "이번 말: 방금 일어난 일에 바로 반응하는 한마디. 한두 문장으로 짧게. 상대를 탓하거나 다그치지 않는다");
        L.add("</상황>");
        return String.join("\n", L);
    }

    /**
     * 공통 프롬프트(reaction.system, 캐릭터 설정이 없을 때)의 답 {content, emotion}. 감정은 공통 후보로 맞춘다.
     * JSON 없는 맨 글은 그 글을 대사로(감정 없음),
     * 깨진 JSON은 IllegalStateException (스모크에서 맨 글 한 줄을 형식 오류로 버려 고정 대사로 갔다)
     */
    public static ReactionLine parse(Llm.Result r, UnaryOperator<String> emotion) {
        JsonNode json = SceneChatPipeline.replyJson(r);
        if (json == null) {
            if (r.text().isBlank()) throw new IllegalStateException("반응 대사 형식 오류: " + r.text());
            return new ReactionLine(r.text().strip(), null);
        }
        // reply → content → JSON 앞에 쓴 글 순서 (공통 프롬프트는 content라 앞 글보다 먼저 본다)
        String content = LlmJson.str(json.path("reply"));
        if (content == null || content.isBlank()) content = LlmJson.str(json.path("content"));
        if (content == null || content.isBlank()) content = SceneChatPipeline.replyText(r.text(), json);
        if (content == null || content.isBlank()) throw new IllegalStateException("반응 대사 형식 오류: " + r.text());
        return new ReactionLine(content.strip(), emotion.apply(LlmJson.str(json.path("emotion"))));
    }
}
