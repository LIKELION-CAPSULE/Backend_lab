package com.capsule.dialogue.service;

import com.capsule.common.settings.RuntimeSettings;
import com.capsule.dialogue.client.Llm;
import com.capsule.dialogue.client.LlmGateway;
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
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * 메이트 답장 (명세 20, ADR 0037 · 0039 · 0040). 캐릭터 설정은 DB(CharacterContent, 원본은 characters/<code>/profile.yml).
 * LLM은 한 번: [mate.system: 정체성 · 지금 장면 · 장면 말투 · 규칙 · 답 형식 (캐시)] + [상황 카드: 이번 턴의 기억 · 설정 카드] + 이번 연결 대화.
 * 서비스와 실험실이 같은 구현을 부른다 (실험실에서 본 품질 = 서비스 품질). 실패하면 예외를 던진다 (서비스는 대체 대사로, 실험실은
 * 오류를 보여 줌). 시간 제한은 부르는 쪽이 지킨다. 답장 파이프라인은 이것 하나다 (ChatPipeline 인터페이스 · SIMPLE은 지움, ADR 0051 · 0054)
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class SceneChatPipeline {

    /** 파이프라인 이름: llm_lab_sessions.pipeline · llm_eval_runs.pipeline 값 */
    public static final String SCENE = "SCENE";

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

    public ChatOutcome reply(ChatInput in, LlmContext ctx) {
        return reply(in, ctx, null);
    }

    /** @param onText null이 아니면 답장 LLM을 스트리밍으로 부르며 지금까지 받은 원문(JSON 그대로)을 넘긴다 (명세 28) */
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
        MateScene.Reply parsed = MateScene.reply(r); // JSON이 아니면(잘림 · 공급자 오류) 예외 → 대체 대사
        // 대사가 없는 답(표정 · 지문만)은 실패로: 서비스가 대체 대사로 넘긴다 (칸 이름이 화면 · 음성으로 나가지 않게)
        if (parsed.line().isBlank()) throw new IllegalStateException("메이트 답에 대사가 없음: " + r.text());
        // 후보 검사 (v10, ADR 0057): 되묻기 · 큰 겹침 · 존댓말이면 탈락. 스트리밍은 이미 화면에 나갔으니 기록만 하고(trace),
        // 스트리밍이 아닐 때(20)는 한 번 더 받아 벌점이 낮은 쪽을 쓴다 (후보 둘 + 조기 확정은 다음 단계)
        DialoguePolicy.Check check = check(in, parsed.line());
        if (check.drop() && onText == null && now.replyRetry()) {
            try {
                Llm.Result again = llm.complete(
                        LlmPurpose.CHAT,
                        blocks,
                        messages,
                        ctx.withPrompts(List.of(system.getId())),
                        null,
                        MateScene.schema(c, MateScene.narrate(in.history())));
                MateScene.Reply second = MateScene.reply(again);
                if (!second.line().isBlank()) {
                    DialoguePolicy.Check c2 = check(in, second.line());
                    if (DialoguePolicy.pick(check, c2) == 1) {
                        parsed = second;
                        r = again;
                        check = c2;
                    }
                }
            } catch (RuntimeException e) { // 탈락한 답도 모델이 쓴 멀쩡한 말: 재시도가 실패하면 그대로 쓴다 (고정 대사로 떨어지지 않게)
                log.warn("답장 재시도 실패, 첫 후보 그대로: {}", e.toString());
            }
        }
        // 문장마다 표정 (명세 20 lines): 말에 섞인 *…* 지문은 문장마다 떼고, 표정이 목록 밖이면 null
        List<ChatOutcome.Line> lines = MateScene.spokenLines(parsed.sentences()).stream()
                .map(l -> new ChatOutcome.Line(MateScene.expression(c, l.emotion()), l.content()))
                .toList();

        Map<String, Object> trace = new LinkedHashMap<>();
        trace.put("episode", c.episode().code());
        trace.put(ASIDE, parsed.aside());
        trace.put(NARRATION, parsed.narration());
        trace.put("pipeline", SCENE);
        trace.put("prompts", PromptVars.versions(List.of(system)));
        trace.put("stage", in.stage());
        trace.put(SCENE_CARD, card);
        trace.put("raw", r.text());
        trace.put("check", check);
        trace.put("move", in.policy().move());
        return ChatOutcome.of(lines, trace);
    }

    /** 후보 검사: 최근 메이트 답과 정책 상태로 (정책이 없는 실험실 · 테스트는 상태 없이 겹침 · 말끝만) */
    static DialoguePolicy.Check check(ChatInput in, String line) {
        ChatInput.Policy p = in.policy();
        com.capsule.dialogue.dto.PolicyState st = p.present() ? p.state() : new com.capsule.dialogue.dto.PolicyState();
        return DialoguePolicy.check(
                line, DialoguePolicy.recentMate(in.history()), st, p.move(), p.userWords(), p.banmal(), p.userAsked());
    }

    public static int userTurns(List<ChatLine> history) {
        return (int) history.stream()
                .filter(l -> ChatMessage.USER.equals(l.sender()))
                .count();
    }
    // 말버릇 규칙(habits: 첫마디 금지 · 연결에 한 번)은 2026-11-30에 뺐다 (ADR 0047): 답장에서는 쓰지 않았고(제약을 쌓지 않는다),
    // 반응도 앞 대사가 대화에 남아 모델이 이미 본다. 설정 칸 · 테이블은 다음 정리 때 지운다 (ADR 0054 '두는 것')
}
