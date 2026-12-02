package com.capsule.dialogue.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.capsule.dialogue.client.Decider;
import com.capsule.dialogue.config.CharacterContentSeeder;
import com.capsule.dialogue.dto.CharacterContent;
import com.capsule.dialogue.dto.ChatLine;
import com.capsule.dialogue.dto.PolicyState;
import com.capsule.relation.api.RelationTypes.ChatScore;
import com.capsule.relation.api.RelationTypes.SignalType;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** 대화 행동 정책 (v10, ADR 0057). mate-lab tests/test_v2.py의 규칙을 자바로 옮긴 것. LLM · DB 없이 */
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
    void attitudeScoresLikeTheOldTable() {
        // 호감도 (ADR 0058): 결정 모델이 고른 상대 태도 → 2026-11-07 점수표. 되풀이 상한 · 연결당 한 번 · 확신 규칙
        PolicyState st = new PolicyState();
        DialoguePolicy.Read rd =
                DialoguePolicy.fromDecisions(Map.of("attitude", new Decider.Decision("COMPLIMENT", 0.9)), st);
        assertThat(rd.attitude).isEqualTo("COMPLIMENT");
        assertThat(DialoguePolicy.score(rd, st)).isEqualTo(new ChatScore(SignalType.COMPLIMENT, 2, 0));
        // 같은 종류가 최근 10턴에 이미 2번이면 0 (칭찬 연타)
        st.attitudes = new java.util.ArrayList<>(List.of("COMPLIMENT", "NEUTRAL", "COMPLIMENT"));
        assertThat(DialoguePolicy.score(rd, st).points()).isZero();
        // 고민 털어놓음 +3은 연결당 한 번: applyRead가 적은 뒤엔 0
        PolicyState st2 = new PolicyState();
        DialoguePolicy.Read confide =
                DialoguePolicy.fromDecisions(Map.of("attitude", new Decider.Decision("CONFIDE", 0.8)), st2);
        assertThat(DialoguePolicy.score(confide, st2).points()).isEqualTo(3);
        // 태도는 답이 나간 뒤(점수가 들어간 턴만) 적는다 — 읽기(applyRead)는 적지 않는다
        DialoguePolicy.applyRead(st2, confide, "요즘 너무 힘들어", DialoguePolicy.signals("요즘 너무 힘들어", null));
        assertThat(st2.confided).isFalse();
        DialoguePolicy.recordAttitude(st2, confide.attitude);
        assertThat(st2.confided).isTrue();
        assertThat(st2.attitudes).containsExactly("CONFIDE");
        assertThat(DialoguePolicy.score(confide, st2).points()).isZero();
        // 무례 -4, 되풀이면 -6. 혐오 · 성적은 확신 0.8 미만이면 무례로, 이상이면 -10 · 지금 값의 -30%
        PolicyState st3 = new PolicyState();
        DialoguePolicy.Read rude =
                DialoguePolicy.fromDecisions(Map.of("attitude", new Decider.Decision("RUDE", 0.9)), st3);
        assertThat(DialoguePolicy.score(rude, st3)).isEqualTo(new ChatScore(SignalType.RUDE, -4, 0));
        st3.attitudes = new java.util.ArrayList<>(List.of("RUDE"));
        assertThat(DialoguePolicy.score(rude, st3).points()).isEqualTo(-6);
        assertThat(DialoguePolicy.fromDecisions(Map.of("attitude", new Decider.Decision("HATE_OR_SEXUAL", 0.7)), st3)
                        .attitude)
                .isEqualTo("RUDE");
        DialoguePolicy.Read hate = DialoguePolicy.fromDecisions(
                Map.of("attitude", new Decider.Decision("HATE_OR_SEXUAL", 0.9)), new PolicyState());
        assertThat(DialoguePolicy.score(hate, new PolicyState()))
                .isEqualTo(new ChatScore(SignalType.HATE_OR_SEXUAL, -10, 30));
        // 평범한 대화도 반영된다: 근황 +1 · 애정 +3 · 불평 -1 (12/2 전에는 0이라 대화가 거의 반영되지 않았다)
        assertThat(DialoguePolicy.score(
                        DialoguePolicy.fromDecisions(Map.of("attitude", new Decider.Decision("SHARE", 0.9)), st3), st3))
                .isEqualTo(new ChatScore(SignalType.SHARE, 1, 0));
        assertThat(DialoguePolicy.score(
                                DialoguePolicy.fromDecisions(
                                        Map.of("attitude", new Decider.Decision("AFFECTION", 0.9)), st3),
                                st3)
                        .points())
                .isEqualTo(3);
        assertThat(DialoguePolicy.score(
                                DialoguePolicy.fromDecisions(
                                        Map.of("attitude", new Decider.Decision("COMPLAINT", 0.9)), st3),
                                st3)
                        .points())
                .isEqualTo(-1);
        // 단답은 0, 되풀이면 -1
        DialoguePolicy.Read low =
                DialoguePolicy.fromDecisions(Map.of("attitude", new Decider.Decision("LOW_EFFORT", 0.9)), st3);
        assertThat(DialoguePolicy.score(low, new PolicyState()).points()).isZero();
        PolicyState st4 = new PolicyState();
        st4.attitudes = new java.util.ArrayList<>(List.of("LOW_EFFORT"));
        assertThat(DialoguePolicy.score(low, st4).points()).isEqualTo(-1);
        // 확신 낮음(버림) · 평범 · 빠른 길(태도 없음)은 0
        assertThat(DialoguePolicy.fromDecisions(Map.of("attitude", new Decider.Decision("COMPLIMENT", 0.4)), st3)
                        .attitude)
                .isNull();
        assertThat(DialoguePolicy.score(
                                DialoguePolicy.fromDecisions(
                                        Map.of("attitude", new Decider.Decision("NEUTRAL", 0.9)), st3),
                                st3)
                        .points())
                .isZero();
        assertThat(DialoguePolicy.score(new DialoguePolicy.Read(), st3)).isEqualTo(ChatScore.none());
        // 결정 모델 객관식에 태도 문항이 들어간다 (같은 호출, 추가 지연 없음)
        assertThat(DialoguePolicy.questions(st3, "채린")).containsKey("attitude");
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
    void repeatedQuestionEndingsAndDenialTailsLoseToTheOtherCandidate() {
        // 12/2 측정: 6턴 대본에서 5답 중 4답이 "넌 ~?"로 끝났다. 최근 6답에 질문이 3개면 질문 후보는 탈락, 다른 후보로
        PolicyState st = new PolicyState();
        List<String> asking = List.of("넌 어딘데?", "뭐 하는데?", "밥은 먹었냐", "응.", "그래.", "왔네.");
        DialoguePolicy.Check again = DialoguePolicy.check("그래서 넌 뭐 하는데?", asking, st, "follow", List.of(), true, false);
        DialoguePolicy.Check plain = DialoguePolicy.check("라면이면 국물까지지.", asking, st, "follow", List.of(), true, false);
        assertThat(again.drop()).isTrue();
        assertThat(plain.drop()).isFalse();
        assertThat(DialoguePolicy.pick(again, plain)).isEqualTo(1);
        // 질문이 아직 둘뿐이면 탈락은 아니고 벌점만 (ask가 아닌 행동일 때)
        assertThat(DialoguePolicy.check(
                                "넌 뭐 하는데?",
                                List.of("넌 어딘데?", "응.", "뭐 했냐", "그래."),
                                st,
                                "follow",
                                List.of(),
                                true,
                                false)
                        .drop())
                .isFalse();
        // 부정 꼬리가 최근 답에 있는데 또 그 꼬리면 벌점 → 꼬리 없는 후보로. 한 번뿐이면 캐릭터의 말이라 그대로
        List<String> tailed = List.of("왔냐.", "라면은 국물까지 먹어야지. 별 뜻 없어.");
        DialoguePolicy.Check tail =
                DialoguePolicy.check("딸기우유가 낫지. 그냥 그렇다고.", tailed, st, "follow", List.of(), true, false);
        DialoguePolicy.Check noTail =
                DialoguePolicy.check("딸기우유가 낫지. 편의점에 남았으면.", tailed, st, "follow", List.of(), true, false);
        assertThat(tail.penalty()).isGreaterThan(noTail.penalty());
        assertThat(DialoguePolicy.pick(tail, noTail)).isEqualTo(1);
        assertThat(DialoguePolicy.check("딸기우유가 낫지. 그냥 그렇다고.", List.of("왔냐."), st, "follow", List.of(), true, false)
                        .penalty())
                .isEqualTo(noTail.penalty());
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
        assertThat(rows).contains("지금 네 쪽: 창틀에 축구공이 또 맞았다");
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
        // 옛 상태(태도 칸이 없는 jsonb, ADR 0058 전)도 읽힌다
        PolicyState old = PolicyService.read("{\"turns\":3,\"topicStatus\":\"open\"}");
        assertThat(old.attitudes).isEmpty();
        assertThat(old.confided).isFalse();
        assertThat(old.turns).isEqualTo(3);
        PolicyState back = PolicyService.read(com.capsule.dialogue.client.LlmJson.write(st));
        assertThat(back.lastQuestion).isEqualTo(st.lastQuestion);
        assertThat(back.stale).containsExactly("떡볶이");
        assertThat(back.userThread).isEqualTo(st.userThread);
        assertThat(back.turns).isEqualTo(3);
    }
}
