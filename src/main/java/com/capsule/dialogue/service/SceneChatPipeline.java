package com.capsule.dialogue.service;

import com.capsule.common.settings.RuntimeSettings;
import com.capsule.dialogue.client.Llm;
import com.capsule.dialogue.client.LlmGateway;
import com.capsule.dialogue.client.LlmJson;
import com.capsule.dialogue.config.DialogueProperties;
import com.capsule.dialogue.domain.ChatMessage;
import com.capsule.dialogue.domain.PromptKey;
import com.capsule.dialogue.domain.PromptVersion;
import com.capsule.dialogue.dto.CharacterContent;
import com.capsule.dialogue.dto.ChatInput;
import com.capsule.dialogue.dto.ChatLine;
import com.capsule.dialogue.dto.ChatOutcome;
import com.capsule.dialogue.dto.LlmContext;
import com.capsule.dialogue.dto.LlmPurpose;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.regex.Pattern;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;

/**
 * 메이트 답장 (ADR 0037 · 0039 · 0040). 캐릭터 설정은 DB(CharacterContent, 원본은 characters/<code>/profile.yml).
 * LLM은 한 번: [mate.system: 정체성 · 지금 장면 · 장면 말투 · 규칙 · 답 형식 (캐시)] + [상황 카드: 이번 턴의 기억 · 설정 카드] + 이번 연결 대화.
 * 에피소드가 있는 설정이 없는 캐릭터는 공통 프롬프트(SimpleChatPipeline). 에피소드 없는 옛 장면 구조(말포이)는 2026-11-29에 지웠다
 */
@Component
@RequiredArgsConstructor
public class SceneChatPipeline implements ChatPipeline {

    /** trace 키: 메이트 답의 숨긴 칸 (DialogueService가 chat_messages.aside에 저장) */
    public static final String ASIDE = "aside";
    /** 지문 (말풍선 위). 품질 테스트가 읽는다 */
    public static final String NARRATION = "narration";
    /** 상황 카드 원문 (어떤 소재가 들어갔는지는 MateScene.materials) */
    public static final String SCENE_CARD = "scene";

    private final LlmGateway llm;
    private final PromptService prompts;
    private final CharacterContents contents;
    private final RuntimeSettings<DialogueProperties> props;

    @Override
    public String name() {
        return SCENE;
    }

    @Override
    public ChatOutcome reply(ChatInput in, LlmContext ctx, Consumer<String> onText) {
        long characterId = in.character().id();
        // 에피소드가 있는 캐릭터 설정이 없으면 LLM 없이 대체 대사 (ADR 0051: 베타는 메이트만, 공통 프롬프트 경로는 지웠다)
        java.util.Optional<CharacterContent> found = contents.mate(characterId);
        if (found.isEmpty()) throw new IllegalStateException("에피소드 설정이 없는 캐릭터 " + characterId + ": 대체 대사로 답함");
        // 장면: in.episode() 그대로 (서비스 = 이 연결에 고정한 장면, 실험실 = 고른 값). 없으면 친밀도로 열린 것 중 마지막
        CharacterContent c =
                found.get().at(in.episode() != null ? in.episode() : found.get().episodeFor(in.stage(), null));
        // 메이트 구조 (ADR 0037): 답장 전 LLM 없이 코드가 기억 · 로어북을 고른다
        PromptVersion system = prompts.resolve(PromptKey.MATE_SYSTEM, characterId, in.pinnedPrompts());
        DialogueProperties now = props.current(); // 운영 설정: 실험실에서 바꾸면 다음 답장부터
        String card = MateScene.card(c, in);
        // 고정 블록만 시스템에 (캐시). 상황 카드는 이번 사용자 말 앞에: 시스템 블록 뒤에 두면 매 턴 바뀌어 그 뒤 대화가 캐시되지 않았다 (ADR 0047)
        List<Llm.SystemBlock> blocks = List.of(
                new Llm.SystemBlock(PromptService.render(system.getBody(), MateScene.systemVars(c, in.stage())), true));
        List<Llm.ChatTurn> messages =
                new ArrayList<>(PromptVars.turns(in.history(), Math.max(MateScene.HISTORY, now.historyLines())));
        PromptVars.cacheHistory(messages);
        messages.add(new Llm.ChatTurn("user", card + "\n\n" + in.userMessage()));
        // 구조화 출력 (ADR 0050): 표정 · 말투 · 소리는 이 메이트 목록 안에서만 (공급자가 막음).
        // 지문은 코드가 정한 턴에만 (ADR 0053): 다른 턴은 스키마가 지문 칸을 빈 값으로 막아 답에 지문이 없다 (aside · narration null)
        Llm.Result r = llm.complete(
                LlmPurpose.CHAT,
                blocks,
                messages,
                ctx.withPrompts(List.of(system.getId())),
                onText,
                MateScene.schema(c, MateScene.narrate(in.history())));

        // 표정 · 지문 · 말: 말은 말풍선, 지문은 그 위에, 표정은 답이 고른 것 (없거나 목록 밖이면 null = 얼굴 그대로)
        MateScene.Reply parsed = MateScene.reply(r); // 구조화 출력을 못 하는 공급자면 세 줄 글로 읽는다
        // 대사가 없는 답(표정 · 지문만)은 실패로: 서비스가 대체 대사로 넘긴다 (칸 이름이 화면 · 음성으로 나가지 않게)
        if (parsed.line().isBlank()) throw new IllegalStateException("메이트 답에 대사가 없음: " + r.text());
        String reply = MateScene.spoken(parsed.line());
        String emotion = MateScene.expression(c, parsed.emotion());

        Map<String, Object> trace = new LinkedHashMap<>();
        trace.put("episode", c.episode().code());
        trace.put(ASIDE, parsed.aside());
        trace.put(NARRATION, parsed.narration());
        trace.put("pipeline", SCENE);
        trace.put("prompts", PromptVars.versions(List.of(system)));
        trace.put("stage", in.stage());
        trace.put(SCENE_CARD, card);
        trace.put("raw", r.text());
        return ChatOutcome.of(reply.strip(), emotion, trace);
    }

    /**
     * 답장 JSON. JSON이 아닌 맨 글이면 null(그 글을 답장으로 씀).
     * 깨진 JSON(토큰 한도로 잘림, 앞이 잘린 `…","emotion":"경멸"}`)은 IllegalStateException: 그대로 두면 말풍선에 JSON 꼬리가 나가서
     * 부르는 쪽이 대체 대사로 돌린다
     */
    public static JsonNode replyJson(Llm.Result r) {
        JsonNode json = LlmJson.objectIn(r.text());
        boolean truncated = "max_tokens".equals(r.stopReason()) || "length".equals(r.stopReason());
        // 깨진 JSON은 JSON 모양일 때만: 맨 글이 기본 형식이라 대사 속 "emotion"이나 {1, 2} 같은 글은 깨진 게 아니다
        if (json == null
                && (truncated
                        || r.text().strip().startsWith("{\"")
                        || JSON_KEY.matcher(r.text()).find()))
            throw new IllegalStateException("답장 JSON이 깨짐 (stop_reason=" + r.stopReason() + "): " + r.text());
        return json;
    }

    /** 답 길이 한 줄 (명세 20, 운영 설정 reply-min-sentences ~ reply-max-sentences): "3~6문장 안팎으로 답한다." */
    public static String length(int min, int max) {
        return (min == max ? min + "문장" : min + "~" + max + "문장") + " 안팎으로 답한다.";
    }

    /** JSON 답의 키 ("reply": · "emotion":) */
    private static final Pattern JSON_KEY = Pattern.compile("\"(reply|emotion)\"\\s*:");

    /** 답장 글 그대로 (메이트는 이걸 MateScene.parse로 나눈다). 옛 형식 · 가짜 AI의 JSON이면 그 reply */
    public static String spoken(Llm.Result r) {
        JsonNode json = replyJson(r);
        String reply = replyText(r.text(), json);
        if ((reply == null || reply.isBlank()) && json != null) reply = LlmJson.str(json.path("content")); // 공통 반응 형식
        if (reply == null || reply.isBlank()) throw new IllegalStateException("빈 답장: " + r.text());
        return reply.strip();
    }

    /** 답장 글: JSON의 reply. 대사를 글로 쓰고 뒤에 {"emotion": …}만 붙인 답(실제 키 평가 76번 중 1번)은 앞의 글 */
    public static String replyText(String text, JsonNode json) {
        if (json == null) return text;
        String reply = LlmJson.str(json.path("reply"));
        if ((reply == null || reply.isBlank()) && text.indexOf('{') > 0) return text.substring(0, text.indexOf('{'));
        return reply;
    }

    public static int userTurns(List<ChatLine> history) {
        return (int) history.stream()
                .filter(l -> ChatMessage.USER.equals(l.sender()))
                .count();
    }
    // 말버릇 규칙(habits: 첫마디 금지 · 연결에 한 번)은 2026-11-30에 뺐다 (ADR 0047): 답장에서는 쓰지 않았고(제약을 쌓지 않는다),
    // 반응도 앞 대사가 대화에 남아 모델이 이미 본다. 설정 칸 · 테이블은 다음 정리 때 지운다
}
