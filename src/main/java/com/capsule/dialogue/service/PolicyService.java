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
import com.capsule.relation.api.RelationTypes.ChatScore;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

/**
 * 파이프라인 v10의 정책 단계 (ADR 0057): 연결마다 대화 상태(dialogue_states)를 들고, 턴 앞에서 행동과 사실 줄을 정하고(코드 · 결정 모델),
 * 답이 나간 뒤 상태를 적는다. 순수 규칙은 {@link DialoguePolicy}, 여기는 상태 저장과 결정 모델 호출.
 * 결정 모델이 실패하면 '받기'로 계속한다 (fail-open, ADR 0047의 기억 정리와 같은 태도)
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class PolicyService {

    /**
     * 정책 읽기는 답장 마감(llm-budget 7초)이 재기 전에 돈다. 결정 모델이 매달리면(HTTP 한도 30초) 그만큼 빈 화면이었다가
     * 마감이 지나 대체 대사가 나갔다. 이만큼 넘으면 실패와 같이 '받기'로 계속한다 (운영 DECIDE p99 1초 · 최대 3.5초, 12/2)
     */
    static final Duration READ_BUDGET = Duration.ofSeconds(2);

    private static final ExecutorService READ_THREADS = Executors.newVirtualThreadPerTaskExecutor();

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
            ChatScore score,
            String attitude,
            Map<String, Object> debug) {}

    /** 답장(20 · 28) 앞: 신호 → 읽기 → 가드 → 사실 줄. episode는 이 연결의 장면 코드 (없으면 stage로 열린 장면) */
    public TurnPlan plan(
            long sessionId,
            long characterId,
            int stage,
            List<ChatLine> history,
            String text,
            String episode,
            LlmContext ctx) {
        return plan(load(sessionId), characterId, stage, history, text, episode, ctx);
    }

    /** 상태를 직접 들고: 실험실 · 평가는 대본 하나 동안 메모리에만 (측정 경로 = 서비스 경로) */
    public TurnPlan plan(
            PolicyState st,
            long characterId,
            int stage,
            List<ChatLine> history,
            String text,
            String episode,
            LlmContext ctx) {
        CharacterContent c = content(characterId, episode, stage);
        CharacterContent.Episode ep = c == null ? null : c.episode();
        String speaker = c == null ? "메이트" : c.speaker();
        String prevUser = history.reversed().stream()
                .filter(l -> ChatMessage.USER.equals(l.sender()))
                .map(ChatLine::content)
                .findFirst()
                .orElse(null);
        DialoguePolicy.Signals sig = DialoguePolicy.signals(text, prevUser);
        DialoguePolicy.Read rd = DialoguePolicy.fastRead(sig, st, text);
        String scene = ep == null ? null : ep.code() + " " + (ep.title() == null ? "" : ep.title());
        if (rd == null) {
            try {
                rd = DialoguePolicy.fromDecisions(
                        decide(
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
        } else if (sig.tired()) {
            // 빠른 길 중 피곤 턴은 호감도 태도만 따로 묻는다 (ADR 0058): "힘들"이 고민 털어놓음(+2)과 겹친다. 실패하면 0점
            try {
                rd.attitude = DialoguePolicy.attitudeOf(decide(
                                DialoguePolicy.view(st, sig, history, text, speaker, scene),
                                DialoguePolicy.attitudeQuestion(speaker),
                                ctx)
                        .get("attitude"));
            } catch (RuntimeException e) {
                log.warn("태도 읽기 실패, 0점: {}", e.toString());
            }
        }
        ChatScore score = DialoguePolicy.score(rd, st); // 호감도 (ADR 0058): 이번 태도를 상태에 적기 전에
        DialoguePolicy.applyRead(st, rd, text, sig);
        List<String> recent = DialoguePolicy.recentMate(history);
        DialoguePolicy.Guarded g = DialoguePolicy.guard(rd.move, st, sig, recent, rd.userAct);
        String material = DialoguePolicy.material(g.move(), st, ep);
        String opened = opened(history);
        DialoguePolicy.Facts f = DialoguePolicy.facts(st, sig, rd, g.move(), material, ep, opened);
        boolean banmal = c == null
                || c.bible() == null
                || (c.bible().contains("반말") && !c.bible().contains("존댓말"));
        ChatInput.Policy policy = new ChatInput.Policy(
                f.rows(), g.move(), st, DialoguePolicy.userWords(history, text, st), sig.question(), banmal);
        return new TurnPlan(
                policy,
                st,
                g.move(),
                material,
                f.ambient(),
                score,
                rd.attitude,
                DialoguePolicy.debug(rd, g, f, material));
    }

    /** READ_BUDGET 안에 끝나지 않으면 예외 (부르는 쪽이 fail-open). 늦은 호출은 버리지 않고 끝까지 돌아 사용량에 남는다 */
    private Map<String, Decider.Decision> decide(String view, Map<String, Decider.Question> questions, LlmContext ctx) {
        try {
            return CompletableFuture.supplyAsync(() -> decider.decide(view, questions, ctx), READ_THREADS)
                    .get(READ_BUDGET.toMillis(), TimeUnit.MILLISECONDS);
        } catch (TimeoutException e) {
            throw new IllegalStateException("정책 읽기가 " + READ_BUDGET.toMillis() + "ms를 넘음");
        } catch (ExecutionException e) {
            throw e.getCause() instanceof RuntimeException r ? r : new IllegalStateException(e.getCause());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }

    /** 답장이 저장된 뒤: 상태를 적는다. scored = 이번 턴 점수가 실제로 들어갔나 (대체 대사 턴은 false → 태도를 적지 않는다, ADR 0058) */
    public void commit(long sessionId, TurnPlan plan, String line, boolean scored) {
        commit(plan, line, scored);
        save(sessionId, plan.state());
    }

    public void commit(long sessionId, TurnPlan plan, String line) {
        commit(sessionId, plan, line, true);
    }

    public void commit(TurnPlan plan, String line) {
        commit(plan, line, true);
    }

    public void commit(TurnPlan plan, String line, boolean scored) {
        if (scored) DialoguePolicy.recordAttitude(plan.state(), plan.attitude());
        DialoguePolicy.commit(plan.state(), plan.move(), line, plan.material(), plan.ambient());
    }

    /** 반응(19) 앞: 말 걸기(IDLE)는 먼저 행동 — 넘겨진 질문 · 장면 소재 · 꺼내 둔 얘기를 사실로. 다른 사건은 사실 줄 없음 */
    public record ReactionPlan(List<String> facts, PolicyState state, String material) {}

    /** 사실 줄 없이 지금 상태만 (고정 대사로 떨어진 반응: 계획의 소재는 안 나갔다) */
    public ReactionPlan stateOnly(long sessionId) {
        return new ReactionPlan(List.of(), load(sessionId), null);
    }

    public ReactionPlan reactionPlan(long sessionId, long characterId, int stage, String trigger, String episode) {
        return reactionPlan(load(sessionId), characterId, stage, trigger, episode);
    }

    public ReactionPlan reactionPlan(PolicyState st, long characterId, int stage, String trigger, String episode) {
        if (!"IDLE".equals(trigger)) return new ReactionPlan(List.of(), st, null);
        CharacterContent c = content(characterId, episode, stage);
        CharacterContent.Episode ep = c == null ? null : c.episode();
        String material = DialoguePolicy.material("initiate", st, ep);
        return new ReactionPlan(DialoguePolicy.idleFacts(st, material), st, material);
    }

    /** 반응 대사가 저장된 뒤 */
    public void commitReaction(long sessionId, ReactionPlan plan, String trigger, String line) {
        commitReaction(plan, trigger, line);
        save(sessionId, plan.state());
    }

    public void commitReaction(ReactionPlan plan, String trigger, String line) {
        PolicyState st = plan.state();
        DialoguePolicy.commitOpened(st, trigger, line);
        if (plan.material() != null) {
            st.mateDoing = plan.material();
            st.used.add(plan.material());
            st.beats = 0;
        } else st.beats++;
    }

    private CharacterContent content(long characterId, String episode, int stage) {
        return contents.mate(characterId)
                .map(x -> x.at(episode != null ? episode : x.episodeFor(stage, null)))
                .orElse(null);
    }

    /** 연결 첫마디(16) 뒤: 질문이면 답 기다림 */
    public void onGreeting(long sessionId, String line) {
        // 이어하기(17)도 open을 불러 같은 첫마디가 다시 온다: 상태가 없을 때(연결 시작)만 적는다.
        // 47로 비운 상태도 행은 있어서, 가린 첫마디가 '답 기다림'으로 돌아오지 않는다
        if (states.existsById(sessionId)) return;
        PolicyState st = new PolicyState();
        DialoguePolicy.commitOpened(st, "GREETING", line);
        save(sessionId, st);
    }

    /** 연결이 끝나면 상태는 버린다 (한 연결 안의 것) */
    public void forget(long sessionId) {
        states.deleteById(sessionId);
    }

    /**
     * 47 연결 중 대화 초기화: 대화에서 나온 상태(질문 · 꺼낸 얘기 · 쓴 소재 · 턴)는 버리고, 장면에서 하던 일과
     * 호감도 되풀이 상한(attitudes · confided)은 남긴다 — 초기화로 같은 점수를 다시 받지 않게. 상태가 없으면(끝난 연결) 만들지 않는다
     */
    public void resetConversation(long sessionId) {
        states.findById(sessionId).ifPresent(s -> {
            PolicyState old = read(s.getState());
            PolicyState fresh = new PolicyState();
            fresh.mateDoing = old.mateDoing;
            fresh.attitudes = old.attitudes;
            fresh.confided = old.confided;
            fresh.resets = old.resets + 1;
            s.update(LlmJson.write(fresh), Instant.now(clock));
            states.save(s);
        });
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
                            // 47 초기화 전에 읽은 상태(LLM을 기다리던 답장 · 반응): 덮어쓰면 비운 대화가 돌아온다.
                            // ponytail: 읽고 쓰는 사이 잠금 없음, 초기화와 같은 순간에 겹치면 한 번 남을 수 있음
                            if (read(s.getState()).resets != st.resets) return;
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
