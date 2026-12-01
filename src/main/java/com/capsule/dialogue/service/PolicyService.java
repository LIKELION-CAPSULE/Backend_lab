package com.capsule.dialogue.service;

import com.capsule.dialogue.client.Decider;
import com.capsule.dialogue.client.LlmJson;
import com.capsule.dialogue.domain.ChatMessage;
import com.capsule.dialogue.domain.DialogueState;
import com.capsule.dialogue.dto.CharacterContent;
import com.capsule.dialogue.dto.ChatInput;
import com.capsule.dialogue.dto.ChatLine;
import com.capsule.dialogue.dto.LlmContext;
import com.capsule.dialogue.dto.PolicyState;
import com.capsule.dialogue.repository.DialogueStateRepository;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

/**
 * 파이프라인 v10의 정책 단계 (ADR 0056): 연결마다 대화 상태(dialogue_states)를 들고, 턴 앞에서 행동과 사실 줄을 정하고(코드 · 결정 모델),
 * 답이 나간 뒤 상태를 적는다. 순수 규칙은 {@link DialoguePolicy}, 여기는 상태 저장과 결정 모델 호출.
 * 결정 모델이 실패하면 '받기'로 계속한다 (fail-open, ADR 0047의 기억 정리와 같은 태도)
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class PolicyService {

    private final DialogueStateRepository states;
    private final Decider decider;
    private final CharacterContents contents;
    private final Clock clock;

    /** 한 턴의 계획: 카드에 갈 것(policy)과 답 뒤에 적을 것 */
    public record TurnPlan(
            ChatInput.Policy policy,
            PolicyState state,
            String move,
            String material,
            String ambient,
            Map<String, Object> debug) {}

    /** 답장(20 · 28) 앞: 신호 → 읽기 → 가드 → 사실 줄. episode는 이 연결의 장면 코드 */
    public TurnPlan plan(
            long sessionId, long characterId, List<ChatLine> history, String text, String episode, LlmContext ctx) {
        PolicyState st = load(sessionId);
        Optional<CharacterContent> found = contents.mate(characterId);
        CharacterContent c = found.map(x -> x.at(episode != null ? episode : x.episodeFor(1, null)))
                .orElse(null);
        CharacterContent.Episode ep = c == null ? null : c.episode();
        String speaker = c == null ? "메이트" : c.speaker();
        String prevUser = history.reversed().stream()
                .filter(l -> ChatMessage.USER.equals(l.sender()))
                .map(ChatLine::content)
                .findFirst()
                .orElse(null);
        DialoguePolicy.Signals sig = DialoguePolicy.signals(text, prevUser);
        DialoguePolicy.Read rd = DialoguePolicy.fastRead(sig, st, text);
        if (rd == null) {
            try {
                String scene = ep == null ? null : ep.code() + " " + (ep.title() == null ? "" : ep.title());
                rd = DialoguePolicy.fromDecisions(
                        decider.decide(
                                DialoguePolicy.view(st, sig, history, text, speaker, scene),
                                DialoguePolicy.questions(st, speaker),
                                ctx),
                        st);
            } catch (RuntimeException e) { // 읽기가 실패해도 답은 한다
                rd = new DialoguePolicy.Read();
                rd.path = "fail-open";
                rd.why = "읽기 실패: " + e;
                log.warn("정책 읽기 실패, 받기로 계속: {}", e.toString());
            }
        }
        DialoguePolicy.applyRead(st, rd, text, sig);
        List<String> recent = DialoguePolicy.recentMate(history);
        DialoguePolicy.Guarded g = DialoguePolicy.guard(rd.move, st, sig, recent, rd.userAct);
        String material = DialoguePolicy.material(g.move(), st, ep);
        String opened = opened(history);
        DialoguePolicy.Facts f = DialoguePolicy.facts(st, sig, rd, g.move(), material, ep, opened);
        boolean banmal = c == null || c.bible() == null || c.bible().contains("반말");
        ChatInput.Policy policy = new ChatInput.Policy(
                f.rows(), g.move(), st, DialoguePolicy.userWords(history, text, st), sig.question(), banmal);
        return new TurnPlan(policy, st, g.move(), material, f.ambient(), DialoguePolicy.debug(rd, g, f, material));
    }

    /** 답장이 저장된 뒤: 상태를 적는다 */
    public void commit(long sessionId, TurnPlan plan, String line) {
        DialoguePolicy.commit(plan.state(), plan.move(), line, plan.material(), plan.ambient());
        save(sessionId, plan.state());
    }

    /** 반응(19) 앞: 말 걸기(IDLE)는 먼저 행동 — 넘겨진 질문 · 장면 소재 · 꺼내 둔 얘기를 사실로. 다른 사건은 사실 줄 없음 */
    public record ReactionPlan(List<String> facts, PolicyState state, String material) {}

    public ReactionPlan reactionPlan(long sessionId, long characterId, String trigger, String episode) {
        PolicyState st = load(sessionId);
        if (!"IDLE".equals(trigger)) return new ReactionPlan(List.of(), st, null);
        CharacterContent.Episode ep = contents.mate(characterId)
                .map(x -> x.at(episode != null ? episode : x.episodeFor(1, null)))
                .map(CharacterContent::episode)
                .orElse(null);
        String material = DialoguePolicy.material("initiate", st, ep);
        return new ReactionPlan(DialoguePolicy.idleFacts(st, material, ep), st, material);
    }

    /** 반응 대사가 저장된 뒤 */
    public void commitReaction(long sessionId, ReactionPlan plan, String trigger, String line) {
        PolicyState st = plan.state();
        DialoguePolicy.commitOpened(st, trigger, line);
        if (plan.material() != null) {
            st.mateDoing = plan.material();
            st.used.add(plan.material());
            st.beats = 0;
        } else st.beats++;
        save(sessionId, st);
    }

    /** 연결 첫마디(16) 뒤: 질문이면 답 기다림 */
    public void onGreeting(long sessionId, String line) {
        PolicyState st = load(sessionId);
        DialoguePolicy.commitOpened(st, "GREETING", line);
        save(sessionId, st);
    }

    /** 연결이 끝나면 상태는 버린다 (한 연결 안의 것) */
    public void forget(long sessionId) {
        states.deleteById(sessionId);
    }

    /** 직전 메이트 줄이 먼저 건 말(첫마디 · 반응: 숨긴 칸이 '상황: '으로 시작)이면 그 말 */
    static String opened(List<ChatLine> history) {
        for (ChatLine l : history.reversed()) {
            if (ChatMessage.USER.equals(l.sender())) return null;
            return l.aside() != null && l.aside().startsWith(MateScene.SITUATION) ? l.content() : null;
        }
        return null;
    }

    PolicyState load(long sessionId) {
        return states.findById(sessionId).map(s -> read(s.getState())).orElseGet(PolicyState::new);
    }

    private void save(long sessionId, PolicyState st) {
        String json = LlmJson.write(st);
        Instant now = Instant.now(clock);
        states.findById(sessionId)
                .ifPresentOrElse(
                        s -> {
                            s.update(json, now);
                            states.save(s);
                        },
                        () -> states.save(new DialogueState(sessionId, json, now)));
    }

    static PolicyState read(String json) {
        try {
            return LlmJson.JSON.readValue(json, PolicyState.class);
        } catch (RuntimeException e) {
            log.warn("대화 상태를 읽지 못해 새로 시작: {}", e.toString());
            return new PolicyState();
        }
    }
}
