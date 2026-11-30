package com.capsule.dialogue.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.capsule.content.api.ContentTypes.CharacterInfo;
import com.capsule.dialogue.config.CharacterContentSeeder;
import com.capsule.dialogue.domain.ChatMessage;
import com.capsule.dialogue.dto.CharacterContent;
import com.capsule.dialogue.dto.ChatInput;
import com.capsule.dialogue.dto.ChatInput.Note;
import com.capsule.dialogue.dto.ChatLine;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** 메이트 구조 (ADR 0037): 기억 고르기 · 되풀이 막기 · 지문 떼기 · 기록 담당 답 읽기 */
class MateSceneTest {

    static final CharacterContent CHAERIN = CharacterContentSeeder.load("chaerin", 2);

    static final List<Note> NOTES = List.of(
            new Note("PROFILE", "사용자는 고2, 미대 준비 중", List.of(), 3),
            new Note("EVENT", "사용자는 강아지 '콩이'를 키움", List.of("강아지", "콩이"), 2),
            new Note("THREAD", "사용자는 11/30 실기 모의평가를 봄", List.of("실기", "모의평가"), 3));

    static ChatInput input(String message, List<ChatLine> history) {
        CharacterInfo info = new CharacterInfo(2, 1, "채린", null, List.of(), "", true, null, null);
        return new ChatInput(info, "민수", 1, null, List.of(), history, message, Map.of(), NOTES);
    }

    static ChatLine user(String text) {
        return new ChatLine(ChatMessage.USER, text);
    }

    static ChatLine mate(String text) {
        return new ChatLine(ChatMessage.CHARACTER, text);
    }

    @Test
    void chaerinRunsOnAnEpisode() {
        assertThat(CHAERIN.episode().code()).isEqualTo("EP01");
        assertThat(MateScene.systemVars(CHAERIN, 1).get("episode")).contains("방과 후 교실");
    }

    @Test
    void cardCarriesOnlyTheMemoriesThisTurnNeeds() {
        // 첫 대화: 늘 아는 것 + 하다 만 이야기. 강아지 얘기는 안 꺼냈으니 없다
        String first = MateScene.card(CHAERIN, input("나 왔어", List.of()), 7L);
        assertThat(first).contains("미대 준비", "실기 모의평가").doesNotContain("콩이");
        // 뒤 턴: 키워드가 걸린 기억만. 하다 만 이야기는 다시 안 넣는다
        List<ChatLine> history = List.of(user("나 왔어"), mate("왔네."));
        String later = MateScene.card(CHAERIN, input("우리 강아지 또 사고 침", history), 7L);
        assertThat(later).contains("미대 준비", "콩이").doesNotContain("실기 모의평가");
        // 공부 세션 개념 · 실제 날짜 · 근황은 카드에 없다 (장면 시간을 따른다, E-8. 근황은 LLM이 장면 안에서, ADR 0042)
        assertThat(first + later).doesNotContain("공부한 지", "쉬는 시간", "실제 날짜", "채린 오늘");
        // 기분은 연결 안에서 같다
        assertThat(MateScene.mood(7L)).isEqualTo(MateScene.mood(7L));
        // 말투 · 대화 예시(few-shot)는 어디에도 넣지 않는다 (ADR 0042: 예시 문장 · 소품을 되풀이했다)
        assertThat(MateScene.systemVars(CHAERIN, 1)).doesNotContainKey("samples");
        assertThat(first + later).doesNotContain("예시");
        // 답 형식은 답장 · 상태 반응이 같은 글 (표정은 단계와 상관없이 전부). 둘은 각자 자리에서 영상통화 중
        // 표정은 이름과 언제 쓰는지(expressionGuide)까지 한 줄씩: 이름만 주면 고르는 기준이 없다 (A6)
        assertThat(MateScene.systemVars(CHAERIN, 1).get("format"))
                .contains("표정: 아래 중 하나", "- 삐짐: 서운하거나", "- 집중: 하던 일을", "지문:", "말:", "영상통화");
        // 표정 줄이 없거나 목록 밖이면 null (얼굴 그대로): 첫 표정('삐짐')으로 바꾸지 않는다 (A1, 명세 19 · 20)
        assertThat(MateScene.expression(CHAERIN, "수줍음")).isEqualTo("수줍음");
        assertThat(MateScene.expression(CHAERIN, "기본")).isNull();
        assertThat(MateScene.expression(CHAERIN, null)).isNull();
        // 장면 글에 소품 · 버릇 목록을 두지 않는다 (매 턴 보여서 그것만 되풀이했다)
        CHAERIN.episodes().forEach(e -> assertThat(e.prompt()).doesNotContain("행동:", "지금 벌어지는 일:"));
        // 로어북: 채린 쪽 사실은 그 얘기가 나올 때만
        assertThat(MateScene.card(CHAERIN, input("너 필통에 뭐 있어?", history), null)).contains("굿즈");
    }

    @Test
    void episodesOpenByIntimacyAndAreFreeOnceAllOpen() {
        assertThat(CHAERIN.episodes())
                .extracting(CharacterContent.Episode::code)
                .containsExactly("EP01", "EP02", "EP03", "EP04", "EP05");
        assertThat(CHAERIN.episodeFor(1, null)).isEqualTo("EP01");
        assertThat(CHAERIN.episodeFor(3, null)).isEqualTo("EP03"); // 열린 것 중 마지막
        assertThat(CHAERIN.episodeFor(3, "EP01")).isEqualTo("EP03"); // 다 열리기 전엔 고른 게 안 먹는다
        assertThat(CHAERIN.episodeFor(5, "EP02")).isEqualTo("EP02"); // 다 열리면 자유롭게
        assertThat(CHAERIN.episodeFor(5, "없음")).isEqualTo("EP05");
    }

    @Test
    void splitsNarrationAndExpressionFromWhatIsSaid() {
        MateScene.Reply r = MateScene.parse("표정: 수줍음\n지문: 펜이 손에서 미끄러진다.\n괜히 창밖을 본다.\n말: 뭐래.\n…화면 상태 안 좋은가 보네.");
        assertThat(r.line()).isEqualTo("뭐래. …화면 상태 안 좋은가 보네.");
        assertThat(r.narration()).isEqualTo("펜이 손에서 미끄러진다. 괜히 창밖을 본다.");
        assertThat(r.emotion()).isEqualTo("수줍음");
        assertThat(r.aside()).isEqualTo("표정: 수줍음\n지문: 펜이 손에서 미끄러진다. 괜히 창밖을 본다.");
        assertThat(MateScene.narration(r.aside())).isEqualTo(r.narration()); // 저장된 aside에서 다시 꺼낸다 (32 기록)
        assertThat(MateScene.narration("속: 귀찮다\n행동: 하품")).isNull(); // 예전 형식 답에는 지문이 없다
        // 형식을 어겨도 표정 줄은 대사로 안 나간다
        assertThat(MateScene.parse("표정: 기본\n그래서 뭐.").line()).isEqualTo("그래서 뭐.");
        assertThat(MateScene.parse("그냥 대사만").line()).isEqualTo("그냥 대사만");
        // 칸 이름 없이 *지문*을 섞어 쓴 답: 지문으로 옮긴다
        MateScene.Reply inline = MateScene.parse("*이어폰을 뺀다.* …뭐야, 졸았냐?");
        assertThat(inline.narration()).isEqualTo("이어폰을 뺀다.");
        assertThat(inline.line()).isEqualTo("…뭐야, 졸았냐?");
        // 대사 없이 끊긴 답은 빈 대사: 부르는 쪽이 대체 대사로 넘긴다 (칸 이름이 화면에 나가지 않게)
        assertThat(MateScene.parse("표정: 웃음\n지문: 웃는다.").line()).isEmpty();
        // '말:'을 빼먹고 지문 다음 줄에 대사를 쓴 답 (2026-11-29 실제 키): 마지막 줄이 대사
        MateScene.Reply unlabeled = MateScene.parse("표정: 기본\n지문: 빨대로 얼음을 젓는다.\n고개를 든다.\n왔냐. 우산은 챙겼냐?");
        assertThat(unlabeled.line()).isEqualTo("왔냐. 우산은 챙겼냐?");
        assertThat(unlabeled.narration()).isEqualTo("빨대로 얼음을 젓는다. 고개를 든다.");
        // 스트리밍: 말 뒤에 다른 칸이 와도 · 칸 이름이 오는 중이어도 대사에 섞지 않는다
        assertThat(ReplyStream.partial("표정: 기본\n말: 왜\n지문: 하품")).isEqualTo("왜");
        assertThat(ReplyStream.partial("표정: 기본\n말: 왜\n표")).isEqualTo("왜");
        // 스트리밍: 지문이 먼저, 대사는 말 줄부터. 다음 칸 이름이 오는 중이면 지문에 섞지 않는다
        assertThat(ReplyStream.partial("표")).isNull();
        assertThat(ReplyStream.partial("표정: 기본\n지문: 하품")).isNull();
        assertThat(MateScene.narration("표정: 기본\n지문: 하품")).isEqualTo("하품");
        assertThat(MateScene.narration("표정: 기본\n지문: 하품한다.\n말")).isEqualTo("하품한다.");
        assertThat(ReplyStream.partial("표정: 기본\n지문: 하품한다.\n말: 왜")).isEqualTo("왜");
        // '말:'까지만 왔을 때(대사 전): 아직 대사 없음. 일반 글로 보고 칸 전체를 흘리면 안 된다 (2026-11-29 운영 QA)
        assertThat(ReplyStream.partial("표정: 기본\n지문: 하품한다.\n말:")).isNull();
        assertThat(ReplyStream.partial("표정: 기본\n지문: 하품한다.\n말: ")).isNull();
        assertThat(ReplyStream.partial("왔네.")).isEqualTo("왔네.");
        // 다음 턴 프롬프트에는 표정 · 지문 칸까지. 지문은 바로 앞 답에만 (앞 답들의 소품을 되풀이하지 않게)
        List<ChatLine> two = List.of(
                user("a"),
                new ChatLine(ChatMessage.CHARACTER, "응", "표정: 웃음\n지문: 빨대를 문다."),
                user("b"),
                new ChatLine(ChatMessage.CHARACTER, "왜", "지문: 하품한다."));
        List<com.capsule.dialogue.client.Llm.ChatTurn> turns = PromptVars.turns(two, 10);
        assertThat(turns.get(1).text()).isEqualTo("표정: 웃음\n말: 응");
        assertThat(turns.getLast().text()).isEqualTo("지문: 하품한다.\n말: 왜");
    }

    /** ADR 0042: 대화는 사용자가 이끈다. 메이트 소재는 할 말이 없을 때만, 그 상황에서만 들어가는 규칙 카드 */
    @Test
    void bringsATopicOnlyWhenThereIsNothingToSay() {
        List<ChatLine> one = List.of(user("나 왔어"), mate("왔네."));
        // 사용자가 얘기를 하고 있으면 몇 턴이 지나도 소재를 넣지 않는다 (PM 테스트: 5턴마다 꺼내니 하던 얘기가 끊겼다)
        List<ChatLine> long_ = new java.util.ArrayList<>();
        for (int i = 0; i < 10; i++) {
            long_.add(user("과제 얘기 " + i));
            long_.add(mate("그래서?"));
        }
        assertThat(MateScene.card(CHAERIN, input("시장 조사가 제일 막막함", long_), 7L)).doesNotContain(MateScene.TOPIC);
        assertThat(MateScene.card(CHAERIN, input("응", one), 7L)).doesNotContain(MateScene.TOPIC);
        for (String talking : List.of("왜?", "??", "ㅠㅠ", "뭔 얘기 하는 거야?", "영화 얘기해 줘"))
            assertThat(MateScene.card(CHAERIN, input(talking, one), 7L))
                    .as(talking)
                    .doesNotContain(MateScene.TOPIC);
        // 할 말이 떨어졌을 때: 자음만 · 심심하다 · 아무 얘기나 해 달라 → 지금 장면 소재 하나
        for (String quiet : List.of("ㅇㅇ", "ㅋㅋㅋㅋ", "…", "아 심심해", "아무 얘기나 해 줘")) {
            String card = MateScene.card(CHAERIN, input(quiet, one), 7L);
            assertThat(card).as(quiet).contains(MateScene.TOPIC);
            String topic = card.substring(card.indexOf(MateScene.TOPIC) + MateScene.TOPIC.length())
                    .split("\n")[0];
            assertThat(CHAERIN.episode().topics()).contains(topic);
        }
        // 장면마다 소재가 넉넉하다 (랜덤으로 뽑아도 한 연결에서 잘 안 겹치게)
        CHAERIN.episodes().forEach(e -> assertThat(e.topics()).as(e.code()).hasSizeGreaterThanOrEqualTo(90));
        // 말 걸기 반응도 지금 장면의 소재를 하나 던진다
        assertThat(MateScene.idleTalk(CHAERIN.at("EP03")))
                .startsWith("이번 말: 한동안 조용해서 네가 먼저 말을 건다. 꺼낼 만한 얘기: ")
                .satisfies(s -> assertThat(CHAERIN.at("EP03").episode().topics())
                        .contains(s.substring(s.indexOf("얘기: ") + "얘기: ".length())));
        // 말투는 장면을 따른다
        assertThat(CHAERIN.toneFor(1)).contains("아직 어색한 단계");
        assertThat(CHAERIN.at("EP03").toneFor(1)).contains("편한 친구");
        // 규칙 카드: 그 말이 나왔을 때만 (영문 대소문자 무시), 키가 없는 다음 말에도 한 턴 더 남는다
        String rule = "AI냐고 묻거나";
        assertThat(MateScene.card(CHAERIN, input("나 왔어", List.of()), null)).doesNotContain(rule);
        assertThat(MateScene.card(CHAERIN, input("너 ai야?", one), null)).contains(rule, "AI라는 것까지만");
        List<ChatLine> confessed = List.of(user("나 너 좋아하는 것 같아"), mate("뭐래."));
        assertThat(MateScene.card(CHAERIN, input("장난 아닌데", confessed), null)).contains("고백하거나");
        // 카드는 소재만: 답 길이 · 피할 것 같은 지시는 넣지 않는다 (2026-11-29)
        assertThat(MateScene.card(CHAERIN, input("나 왔어", List.of()), 7L))
                .doesNotContain("이번 답")
                .doesNotContain("피할 것");
        // 메이트 자신의 답에 나온 낱말로는 카드를 넣지 않는다 (같은 소품을 되풀이하게 된다)
        List<ChatLine> echoed = List.of(user("나 왔어"), mate("왔네."), user("그냥 있었어"), mate("딸기우유 사 올걸."));
        assertThat(MateScene.card(CHAERIN, input("그러게 말이야", echoed), null)).doesNotContain("최애 음료");
        assertThat(MateScene.card(CHAERIN, input("딸기우유 좋아해?", one), null)).contains("최애 음료");
    }

    @Test
    void stripsStageDirections() {
        assertThat(MateScene.spoken("*펜을 돌리며* 뭐래. (한숨) 됐어.")).isEqualTo("뭐래. 됐어.");
        assertThat(MateScene.spoken("*끄덕*")).isEqualTo("*끄덕*");
    }

    @Test
    void readsTheMemoryWriter() {
        MemoryKeeper.Written w = MemoryKeeper.written(
                "{\"kind\": \"THREAD\", \"content\": \"사용자는 11/30 실기 모의평가를 봄\", \"keywords\": [\"실기\", \"a\", \"모의평가\"], \"importance\": 3}");
        assertThat(w).isEqualTo(new MemoryKeeper.Written("THREAD", "사용자는 11/30 실기 모의평가를 봄", "실기,모의평가", 3));
        // 옛 형식 · 가짜 AI의 맨 글
        assertThat(MemoryKeeper.written("사용자는 고2")).isEqualTo(new MemoryKeeper.Written("PROFILE", "사용자는 고2", "", 2));
    }
}
