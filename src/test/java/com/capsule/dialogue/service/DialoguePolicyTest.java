package com.capsule.dialogue.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.capsule.dialogue.client.Decider;
import com.capsule.dialogue.config.CharacterContentSeeder;
import com.capsule.dialogue.dto.CharacterContent;
import com.capsule.dialogue.dto.ChatLine;
import com.capsule.dialogue.dto.PolicyState;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** 대화 행동 정책 (v10, ADR 0056). mate-lab tests/test_v2.py의 규칙을 자바로 옮긴 것. LLM · DB 없이 */
class DialoguePolicyTest {

    static final CharacterContent CHAERIN = CharacterContentSeeder.load("chaerin", 1);

    static ChatLine user(String s) {
        return new ChatLine("USER", s, null);
    }

    static ChatLine mate(String s) {
        return new ChatLine("CHARACTER", s, null);
    }

    @Test
    void laughAfterOpenQuestionIsDeflectedAndTeased() {
        // 메이트 "떡볶이를 먹으러 갈래?" → 사용자 "ㅋㅋㅋ": 코드가 읽는다(결정 모델 없이), 질문은 넘겨짐, 지친 낱말은 조사를 뗀다
        PolicyState st = new PolicyState();
        st.lastQuestion = new PolicyState.Question("떡볶이를 먹으러 갈래?", "open");
        DialoguePolicy.Signals sig = DialoguePolicy.signals("ㅋㅋㅋ", "배고프다");
        assertThat(sig.laugh()).isTrue();
        DialoguePolicy.Read rd = DialoguePolicy.fastRead(sig, st, "ㅋㅋㅋ");
        assertThat(rd.move).isEqualTo("tease");
        assertThat(rd.stale).containsExactly("떡볶이", "먹으러");
        DialoguePolicy.applyRead(st, rd, "ㅋㅋㅋ", sig);
        assertThat(st.lastQuestion.status()).isEqualTo("deflected");
        DialoguePolicy.Facts f = DialoguePolicy.facts(st, sig, rd, "tease", null, CHAERIN.episode(), null);
        assertThat(f.rows()).containsExactly("네가 물은 '떡볶이를 먹으러 갈래?'에 상대는 답 대신 웃기만 했다.");
        // 되묻기 후보는 탈락, 받는 후보가 나간다
        List<String> recent = List.of("왔냐.", "떡볶이를 먹으러 갈래?");
        DialoguePolicy.Check a =
                DialoguePolicy.check("그래서 떡볶이 먹으러 갈래 말래?", recent, st, "tease", List.of(), true, false);
        DialoguePolicy.Check b = DialoguePolicy.check("웃기만 하냐. 배고프다며.", recent, st, "tease", List.of(), true, false);
        assertThat(a.reask()).isTrue();
        assertThat(a.drop()).isTrue();
        assertThat(DialoguePolicy.pick(a, b)).isEqualTo(1);
    }

    @Test
    void guardsKeepTheConversationMoving() {
        PolicyState st = new PolicyState();
        DialoguePolicy.Signals plain = DialoguePolicy.signals("그랬구나", null);
        // 답 안 받은 질문 위에 또 묻지 않는다
        st.lastQuestion = new PolicyState.Question("뭐 먹었어?", "open");
        assertThat(DialoguePolicy.guard("ask", st, plain, List.of("뭐 먹었어?"), null)
                        .move())
                .isEqualTo("follow");
        // 가라앉은 상대는 놀리거나 화제를 돌리지 않는다 (두 턴)
        st = new PolicyState();
        st.userMood = "불안";
        st.moodTurn = 3;
        st.turns = 4;
        assertThat(DialoguePolicy.guard("tease", st, plain, List.of(), null).move())
                .isEqualTo("follow");
        // 상대가 꺼내 둔 얘기가 있으면 화제 전환 대신 거기로
        st = new PolicyState();
        st.userThread = new PolicyState.Thread("나 내일 면접 있어서 좀 떨려", 0);
        st.turns = 3;
        assertThat(DialoguePolicy.guard("switch", st, plain, List.of(), null).move())
                .isEqualTo("follow");
        // 간다는 말에는 새 얘기를 꺼내지 않는다 (맨 끝 규칙)
        st = new PolicyState();
        st.topicStatus = "exhausted";
        DialoguePolicy.Guarded g =
                DialoguePolicy.guard("switch", st, DialoguePolicy.signals("나 이제 갈게", null), List.of(), "farewell");
        assertThat(g.move()).isEqualTo("follow");
        assertThat(g.why()).anyMatch(w -> w.contains("간다는 말"));
    }

    @Test
    void readFromDecisionsDropsLowConfidence() {
        PolicyState st = new PolicyState();
        DialoguePolicy.Read rd = DialoguePolicy.fromDecisions(
                Map.of(
                        "move", new Decider.Decision("tease", 0.3),
                        "user_mood", new Decider.Decision("불안", 0.4),
                        "user_act", new Decider.Decision("share", 0.9)),
                st);
        assertThat(rd.move).isEqualTo("follow");
        assertThat(rd.userMood).isNull();
        assertThat(rd.why).contains("버림");
        DialoguePolicy.applyRead(
                st, rd, "오늘 체육 시간에 축구 하다가 창문 깼어", DialoguePolicy.signals("오늘 체육 시간에 축구 하다가 창문 깼어", null));
        assertThat(st.userThread.text()).isEqualTo("오늘 체육 시간에 축구 하다가 창문 깼어");
        assertThat(DialoguePolicy.questions(st, "채린"))
                .containsKeys("move", "topic_status", "user_act", "user_mood")
                .doesNotContainKey("pending");
    }

    @Test
    void checkerPenalizesHabitsAdviceAndRegreeting() {
        PolicyState st = new PolicyState();
        List<String> recent = List.of("열쇠 갖다줘야 해서 바빠.", "나 열쇠 갖다줘야 한다니까.", "밥 먹어, 민준.", "알았어, 민준.", "됐어 민준.");
        DialoguePolicy.Check c =
                DialoguePolicy.check("열쇠 갖다줘야 하니까 끊자, 민준.", recent, st, "follow", List.of(), true, false);
        assertThat(c.echo()).contains("민준").anyMatch(e -> e.startsWith("열쇠갖다"));
        assertThat(c.penalty()).isGreaterThan(0);
        // 상대가 꺼낸 낱말(면접)은 말버릇이 아니다
        List<String> many = List.of("면접 몇 시야.", "면접 준비는 했고.", "면접 전날인데.");
        assertThat(DialoguePolicy.check("면접 잘 봐.", many, st, "follow", List.of("면접"), true, false)
                        .echo())
                .isEmpty();
        // 존댓말은 탈락, '필요.'는 존댓말이 아니다
        assertThat(DialoguePolicy.check("네, 알겠습니다.", List.of(), st, "follow", List.of(), true, false)
                        .drop())
                .isTrue();
        assertThat(DialoguePolicy.check("그게 필요.", List.of(), st, "follow", List.of(), true, false)
                        .honorific())
                .isFalse();
        // 묻지 않았는데 조언으로 끝나면 벌점, 물었으면 아니다
        assertThat(DialoguePolicy.check("시장 조사부터 해. 자료 찾아봐.", List.of(), st, "follow", List.of(), true, false)
                        .advice())
                .isEqualTo(2);
        assertThat(DialoguePolicy.check("시장 조사부터 해.", List.of(), st, "follow", List.of(), true, true)
                        .advice())
                .isZero();
        // 직전 답이 연결 인사면 인사로 시작하는 후보에 벌점
        st.lastMate = new PolicyState.LastMate("켰네. 나 주번이라 아직 교실이야.", "greet");
        assertThat(DialoguePolicy.check("어, 안녕. 민준이었네.", List.of("켰네."), st, "answer", List.of(), true, false)
                        .regreet())
                .isTrue();
        // 첫머리 "…"도 최근 둘 이상이 그랬으면 말버릇
        assertThat(DialoguePolicy.check(
                                "...응.", List.of("...뭐.", "...그래.", "알았어."), st, "follow", List.of(), true, false)
                        .echo())
                .contains("첫머리 …");
    }

    @Test
    void commitTracksQuestionsAnywhereInTheLineAndOpenedLines() {
        PolicyState st = new PolicyState();
        DialoguePolicy.commit(st, "answer", "응이 다야? 무슨 면접인지 말해 봐. 그래야 뭐라도 하지.", null, null);
        assertThat(st.lastQuestion).isEqualTo(new PolicyState.Question("응이 다야?", "open"));
        assertThat(st.moves).containsExactly("answer");
        assertThat(st.turns).isEqualTo(1);
        // 말 걸기 앞: 물어 놓고 조용해졌으면 넘겨진 질문 + 장면 소재
        List<String> rows = DialoguePolicy.idleFacts(st, "창틀에 축구공이 또 맞았다", CHAERIN.episode());
        assertThat(rows.get(0)).startsWith("네가 물은 '응이 다야?'에 상대는 아직 아무 말이 없다");
        assertThat(rows).contains("지금 너는 창틀에 축구공이 또 맞았다");
        assertThat(st.lastQuestion.status()).isEqualTo("deflected");
        // 먼저 건 말이 질문이면 답 기다림
        DialoguePolicy.commitOpened(st, "RETURN", "어디 갔다 왔어?");
        assertThat(st.lastQuestion).isEqualTo(new PolicyState.Question("어디 갔다 왔어?", "open"));
        // 직전 메이트 줄이 먼저 건 말(숨긴 칸 '상황: ')이면 다음 답장에 사실로
        List<ChatLine> history =
                List.of(user("ㅇㅇ"), mate("응."), new ChatLine("CHARACTER", "말도 없이 가냐.", "상황: 사용자가 돌아왔다"));
        assertThat(PolicyService.opened(history)).isEqualTo("말도 없이 가냐.");
        assertThat(PolicyService.opened(List.of(mate("응."), user("응")))).isNull();
    }

    @Test
    void stateRoundTripsThroughJson() {
        PolicyState st = new PolicyState();
        st.lastQuestion = new PolicyState.Question("뭐 해?", "open");
        st.stale = new java.util.ArrayList<>(List.of("떡볶이"));
        st.userThread = new PolicyState.Thread("면접", 2);
        st.turns = 3;
        PolicyState back = PolicyService.read(com.capsule.dialogue.client.LlmJson.write(st));
        assertThat(back.lastQuestion).isEqualTo(st.lastQuestion);
        assertThat(back.stale).containsExactly("떡볶이");
        assertThat(back.userThread).isEqualTo(st.userThread);
        assertThat(back.turns).isEqualTo(3);
    }
}
