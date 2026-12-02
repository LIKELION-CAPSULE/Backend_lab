package com.capsule.dialogue.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.capsule.dialogue.client.Decider;
import com.capsule.dialogue.domain.DialogueState;
import com.capsule.dialogue.dto.PolicyState;
import com.capsule.dialogue.repository.DialogueStateRepository;
import com.capsule.relation.api.RelationTypes.ChatScore;
import com.capsule.relation.api.RelationTypes.SignalType;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;

/** 정책 계획의 결정 모델 호출 (DB 없음, 결정 모델은 mock) */
class PolicyServiceTest {

    @Test
    void tiredFastPathStillAsksTheAttitudeQuestionForAffinity() {
        // "힘들" 같은 피곤 낱말은 빠른 길(결정 모델 없이 empathize)인데, 고민 털어놓음(+2)의 대표 예와 겹친다 (ADR 0058).
        // 그 턴은 태도 문항 하나만 따로 묻고, 행동은 빠른 길 그대로
        Decider decider = mock(Decider.class);
        CharacterContents contents = mock(CharacterContents.class); // mate() → Optional.empty(): 메이트 설정 없이
        PolicyService policy = new PolicyService(null, decider, contents, Clock.systemUTC());
        when(decider.decide(anyString(), argThat(q -> q.keySet().equals(java.util.Set.of("attitude"))), any()))
                .thenReturn(Map.of("attitude", new Decider.Decision("CONFIDE", 0.9)));

        PolicyService.TurnPlan plan = policy.plan(new PolicyState(), 2, 1, List.of(), "요즘 너무 힘들어서 포기하고 싶어", null, null);

        assertThat(plan.move()).isEqualTo("empathize"); // 빠른 길 그대로
        assertThat(plan.attitude()).isEqualTo("CONFIDE");
        assertThat(plan.score()).isEqualTo(new ChatScore(SignalType.CONFIDE, 3, 0));
        verify(decider).decide(anyString(), argThat(q -> q.size() == 1 && q.containsKey("attitude")), any());

        // 웃음만 · 맞장구는 결정 모델을 부르지 않는다 (옛 표에서도 0점)
        PolicyService.TurnPlan laugh = policy.plan(new PolicyState(), 2, 1, List.of(), "ㅋㅋㅋ", null, null);
        assertThat(laugh.score()).isEqualTo(ChatScore.none());
        verify(decider, org.mockito.Mockito.times(1)).decide(anyString(), any(), any());
    }

    @Test
    void hungDeciderFailsOpenWithinTheReadBudget() {
        // 결정 모델이 매달려도 답장 마감(7초)을 먹지 않는다: READ_BUDGET이 지나면 받기로 계속
        Decider decider = mock(Decider.class);
        PolicyService policy = new PolicyService(null, decider, mock(CharacterContents.class), Clock.systemUTC());
        when(decider.decide(anyString(), any(), any())).thenAnswer(a -> {
            Thread.sleep(10_000);
            return Map.of();
        });

        long started = System.nanoTime();
        PolicyService.TurnPlan plan = policy.plan(new PolicyState(), 2, 1, List.of(), "오늘 회사에서 이상한 일이 있었어", null, null);

        assertThat(java.time.Duration.ofNanos(System.nanoTime() - started))
                .isLessThan(PolicyService.READ_BUDGET.plusSeconds(1));
        assertThat((String) plan.debug().get("read")).startsWith("fail-open");
    }

    @Test
    void stateReadBeforeAResetDoesNotComeBackWhenTheLateReplyCommits() {
        // 47 초기화 동안 LLM을 기다리던 답장 · 반응이 초기화 전에 읽은 상태를 뒤늦게 저장하면 비운 대화가 돌아왔다
        DialogueStateRepository repo = mock(DialogueStateRepository.class);
        DialogueState row = new DialogueState(
                7L, "{\"turns\":3,\"userThread\":{\"text\":\"토마토 키우는 얘기\",\"turn\":2}}", Instant.now());
        when(repo.findById(7L)).thenReturn(Optional.of(row));
        PolicyService policy =
                new PolicyService(repo, mock(Decider.class), mock(CharacterContents.class), Clock.systemUTC());

        PolicyState before = policy.load(7L);
        policy.resetConversation(7L);
        policy.commitReaction(7L, new PolicyService.ReactionPlan(List.of(), before, null), "IDLE", "뭐 해?");

        PolicyState now = PolicyService.read(row.getState());
        assertThat(now.userThread).isNull();
        assertThat(now.turns).isZero();
        assertThat(now.resets).isEqualTo(1);
    }
}
