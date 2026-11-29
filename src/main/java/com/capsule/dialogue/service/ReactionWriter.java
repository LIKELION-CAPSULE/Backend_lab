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
import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.UnaryOperator;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;

/**
 * 상태 반응 대사(명세 19)를 LLM으로 쓴다. 상태 변화(인사 · 자리 비움 · 복귀 · 말 걸기)는 LLM이 대사와 표정을 같이 고르고,
 * 동작 이벤트(졸음 · 하품 · 손 흔들기 · 고개 돌림)는 미리 쓴 대사 (어떤 trigger를 LLM으로 할지는 reaction-llm-triggers, ADR 0022 결정 18).
 * 캐릭터 설정(DB)이 있으면 바이블 · 규칙만 끼운 고정 블록(scene.reaction, 캐시) + 반응 카드(이 상황 예시 두 줄),
 * 없으면 공통 프롬프트(reaction.system). 답장의 관계 설명 · 말투 샘플은 넣지 않는다: 예시가 이미 그 단계 대사다.
 * 시간 제한(llm-budget)은 부르는 쪽이 지킨다: 실험실은 늦어도 끝까지 받아서 실제 지연을 본다.
 */
@Component
@RequiredArgsConstructor
public class ReactionWriter {

    private final LlmGateway llm;
    private final PromptService prompts;
    private final FixedLines fixed;
    private final RuntimeSettings<DialogueProperties> props;
    /** 오늘 근황을 넣는 상태 변화: 연결 첫 인사만 (다른 상태 변화에도 넣었더니 한마디마다 근황을 꺼냈다) */
    private static final List<String> TODAY_TRIGGERS = List.of("GREETING");

    private final CharacterContents contents;
    private final ExpressionPicker expressionPicker;
    private final Clock clock;
    private final EpisodeService episodes;

    public boolean usesLlm(String trigger) {
        return props.current().reactionLlmTriggers() != null
                && props.current().reactionLlmTriggers().contains(trigger);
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
        Optional<CharacterContent> content = contents.find(character.id());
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
                recent.isEmpty() ? "없음" : PromptVars.transcript(recent, PromptVars.name(nickname), character.name()));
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

    /** 캐릭터 설정이 있는 캐릭터: 반응 고정 블록(scene.reaction) + 반응 카드. 표정은 그 캐릭터의 표정 목록에서 */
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
        PromptVersion system = prompts.resolve(PromptKey.SCENE_REACTION, c.characterId(), pinned);
        String situation = fixed.situation(c.characterId(), trigger, intensity, pinned);
        // 방금 나눈 대화는 답장처럼 메시지로, 일어난 일은 사용자 차례로 ("상태가 바뀌었다"만 주면 외모가 바뀐 걸로 읽었다)
        List<Llm.ChatTurn> messages = new ArrayList<>(PromptVars.turns(recent, recent.size()));
        messages.add(new Llm.ChatTurn("user", "(방금 일어난 일: " + situation + ")"));
        Llm.Result r = llm.complete(
                LlmPurpose.REACTION,
                List.of(
                        new Llm.SystemBlock(
                                PromptService.render(
                                        system.getBody(),
                                        Map.of(
                                                "bible",
                                                // 에피소드가 있으면 지금 장면도 (ADR 0037): 인사 · 자리 비움 반응이 장면 안에서 나오게
                                                c.episode() == null
                                                        ? c.bible()
                                                        : c.bible() + "\n\n# 지금 장면\n"
                                                                + c.episode()
                                                                        .prompt()
                                                                        .strip(),
                                                "rules",
                                                c.rules(),
                                                "speaker",
                                                c.speaker(),
                                                "format",
                                                c.episode() == null
                                                        ? c.speaker() + "의 대사만 쓴다."
                                                        : MateScene.format(c.expressions()))),
                                true),
                        new Llm.SystemBlock(
                                card(
                                        c,
                                        nickname,
                                        summary,
                                        recent,
                                        TODAY_TRIGGERS.contains(trigger) ? SceneChatPipeline.today(c, clock) : null,
                                        c.toneFor(stage),
                                        examples(c, trigger, intensity, stage, nickname),
                                        // 말 걸기는 지금 장면의 얘깃거리를 하나 던진다 (2026-11-29)
                                        "IDLE".equals(trigger) ? MateScene.idleTalk(c, stage) : null),
                                false)),
                messages,
                ctx.withPrompts(List.of(system.getId())),
                null);
        // 채팅은 스트리밍으로 이미 보인 글이라 떼지 않는다 (채팅에선 "흥," 시작이 23턴 중 0번)
        String said = SceneChatPipeline.spoken(r);
        // 메이트는 답장처럼 표정 · 지문 · 말로 쓴다 (2026-11-29): 지문은 대사 위에, 고른 표정이 목록 안이면 그대로
        MateScene.Reply mate = c.episode() == null ? null : MateScene.parse(said);
        if (mate != null && mate.line().isBlank())
            throw new IllegalStateException("메이트 반응에 대사가 없음: " + said); // 부르는 쪽이 미리 쓴 대사로
        String line = SceneChatPipeline.dropOpening(c, mate == null ? said : mate.line());
        String emotion = mate != null && c.expressions().contains(mate.emotion())
                ? mate.emotion()
                // 표정은 다 쓴 대사를 보고 결정 모델이 그 캐릭터 표정 목록에서 (ADR 0028)
                : expressionPicker.pick(c, "(방금 일어난 일: " + situation + ")", line, ctx);
        return new ReactionLine(line, emotion, mate == null ? null : mate.narration());
    }

    /**
     * 이번 상황의 미리 쓴 대사 두 줄 (말투 예시). 강도 칸(AWAY_2)에 없으면 기본 칸(AWAY).
     * 두 줄: 한 줄만 주면 실제 키 평가에서 그대로 따라 했다
     */
    public static List<String> examples(
            CharacterContent c, String trigger, Integer intensity, int stage, String nickname) {
        List<CharacterContent.Line> lines = c.linesFor(FixedLines.key(trigger, intensity), stage);
        if (lines.isEmpty()) lines = c.linesFor(trigger, stage);
        return lines.stream()
                .limit(2)
                .map(l -> PromptVars.named(l.text(), nickname))
                .toList();
    }

    /** 상태 반응의 상황 카드. 지난 세션 흐름 · 오늘 근황이 있으면 다시 만난 사이처럼 (연결 첫 인사) */
    public static String card(
            CharacterContent c,
            String nickname,
            String summary,
            List<ChatLine> recent,
            String today,
            String tone,
            List<String> examples) {
        return card(c, nickname, summary, recent, today, tone, examples, null);
    }

    /** @param talk 말 걸기에서 메이트가 먼저 꺼낼 얘기 줄(MateScene.idleTalk). 있으면 '이번 말' 줄 대신 */
    public static String card(
            CharacterContent c,
            String nickname,
            String summary,
            List<ChatLine> recent,
            String today,
            String tone,
            List<String> examples,
            String talk) {
        List<String> L = new ArrayList<>();
        L.add("<상황>");
        L.add("사용자: " + nickname);
        // 관계 설명 한 줄: 예시 두 줄만 주면 단계 4도 단계 1처럼 차가웠다 (2026-11-06 품질 테스트, haiku)
        if (tone != null && !tone.isBlank()) L.add("지금 이 사람과의 사이: " + tone.replace("\n", " "));
        if (today != null) L.add(c.speaker() + " 오늘: " + today);
        if (summary != null && !summary.isBlank()) L.add("<지난 세션 흐름 (최근 것이 아래)>\n" + summary + "\n</지난 세션 흐름>");
        if (!examples.isEmpty())
            L.add("<이럴 때 말투 예시 (분위기만, 그대로 쓰지 않는다)>\n- " + String.join("\n- ", examples) + "\n</이럴 때 말투 예시>");
        List<String> avoid = SceneChatPipeline.avoid(c, recent);
        if (!avoid.isEmpty()) L.add("피할 것: " + String.join(" / ", avoid));
        L.add(talk != null ? talk : "이번 말: 방금 일어난 일에 바로 반응하는 한마디. 한두 문장으로 짧게. 예시 문장은 그대로 쓰지 않는다. 사용자를 탓하거나 다그치지 않는다");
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
