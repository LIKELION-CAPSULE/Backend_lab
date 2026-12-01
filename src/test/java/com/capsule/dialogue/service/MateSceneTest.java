package com.capsule.dialogue.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.capsule.content.api.ContentTypes.CharacterInfo;
import com.capsule.dialogue.config.CharacterContentSeeder;
import com.capsule.dialogue.domain.ChatMessage;
import com.capsule.dialogue.dto.CharacterContent;
import com.capsule.dialogue.dto.ChatInput;
import com.capsule.dialogue.dto.ChatInput.Note;
import com.capsule.dialogue.dto.ChatLine;
import com.capsule.dialogue.dto.ChatOutcome;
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
        return new ChatInput(info, "민수", 1, null, history, message, Map.of(), NOTES);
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
        String first = MateScene.card(CHAERIN, input("나 왔어", List.of()));
        assertThat(first).contains("미대 준비", "실기 모의평가").doesNotContain("콩이");
        // 뒤 턴: 키워드가 걸린 기억만. 하다 만 이야기는 다시 안 넣는다
        List<ChatLine> history = List.of(user("나 왔어"), mate("왔네."));
        String later = MateScene.card(CHAERIN, input("우리 강아지 또 사고 침", history));
        assertThat(later).contains("미대 준비", "콩이").doesNotContain("실기 모의평가");
        // 기억의 주어 '사용자'는 상대 이름으로, 칸 제목은 이름뿐 지시문 없이 (ADR 0053). 오늘 기분 줄은 없다
        assertThat(first)
                .contains("<네가 아는 이 사람>\n- 민수는 고2", "<하다 만 이야기 (오늘 한 번 묻는다)>\n- 민수는 11/30")
                .doesNotContain("사용자", "슬쩍", "단정하지", "오늘 네 기분");
        assertThat(later).contains("<방금 말에 떠오른 기억>\n- 민수는 강아지");
        // 공부 세션 개념 · 실제 날짜 · 근황은 카드에 없다 (장면 시간을 따른다, E-8. 근황은 LLM이 장면 안에서, ADR 0042)
        assertThat(first + later).doesNotContain("공부한 지", "쉬는 시간", "실제 날짜", "채린 오늘");
        // 대화 예시(ADR 0055)는 v10에서 뺐다 (ADR 0057): 고정 블록에도 카드에도 없다
        assertThat(MateScene.systemVars(CHAERIN, 1)).doesNotContainKey("examples");
        assertThat(first + later)
                .doesNotContain("예시", CHAERIN.examples().getFirst().mate());
        // 정책이 준 사실 줄은 카드 끝에 그대로 (지시 줄은 없다)
        ChatInput withFacts = new ChatInput(
                new CharacterInfo(2, 1, "채린", null, List.of(), "", true, null, null),
                "민수",
                1,
                null,
                history,
                "ㅋㅋㅋ",
                Map.of(),
                NOTES,
                null,
                new ChatInput.Policy(
                        List.of("네가 물은 '떡볶이 먹으러 갈래?'에 상대는 답 대신 웃기만 했다."), "tease", null, List.of(), false, true));
        assertThat(MateScene.card(CHAERIN, withFacts)).endsWith("네가 물은 '떡볶이 먹으러 갈래?'에 상대는 답 대신 웃기만 했다.\n</상황>");
        // 답 형식은 답장 · 상태 반응이 같은 글 (표정은 단계와 상관없이 전부). 표정 · 목소리는 이름만 (ADR 0053: 설명 줄 없이.
        // 고를 값은 스키마가 막는다). 지문 정의는 속마음 · 상황 한 줄: "소설처럼" · "왜 이렇게 말하는지"(메타 지문) · 앞 지문 금지(코드가
        // 간격을 둔다) · 영상통화 전제(mate.system 첫 줄과 중복)는 뺐다 (독립 심사 2026-12-01)
        assertThat(MateScene.systemVars(CHAERIN, 1).get("format"))
                .contains(
                        "lines:",
                        "expression: 이 문장을 말할 때 네 표정",
                        "- 삐짐\n",
                        "- 집중\n",
                        "line: 그 문장",
                        "narration: 이 말을 하는 지금 네 속마음")
                .doesNotContain("서운하거나", "하던 일을", "쌀쌀맞게 받을 때", "한두 문장")
                .doesNotContain("소설처럼", "왜 이렇게 말하는지", "앞 지문", "영상통화");
        // 표정 줄이 없거나 목록 밖이면 null (얼굴 그대로): 첫 표정('삐짐')으로 바꾸지 않는다 (A1, 명세 19 · 20)
        assertThat(MateScene.expression(CHAERIN, "수줍음")).isEqualTo("수줍음");
        assertThat(MateScene.expression(CHAERIN, "기본")).isNull();
        assertThat(MateScene.expression(CHAERIN, null)).isNull();
        // 장면 글에 소품 · 버릇 목록을 두지 않는다 (매 턴 보여서 그것만 되풀이했다)
        CHAERIN.episodes().forEach(e -> assertThat(e.prompt()).doesNotContain("행동:", "지금 벌어지는 일:"));
        // 로어북: 채린 쪽 사실은 그 얘기가 나올 때만. 카드 글은 2인칭이고 상대는 '상대' (3인칭 '채린이' · '사용자'는 없다)
        String lore = MateScene.card(CHAERIN, input("너 필통에 뭐 있어?", history));
        assertThat(lore).contains("<방금 나온 얘기에 대해>\n- 좋아하는 것 · 싫어하는 것: 딸기우유는 네가").doesNotContain("채린이 ", "사용자");
    }

    @Test
    void narrationOnlyOnTurnsTheCodePicks() {
        // 지문 칸은 코드가 정한 턴에만 (ADR 0053): 이번 연결 첫 답 · 최근 메이트 줄 두 개에 지문이 없을 때. 많아야 세 답에 하나.
        // 반응은 늘 지문까지 쓰므로 반응 직후를 또 지문으로 치지 않는다 (지문이 연달아 나와 같은 생각이 겹쳤다, 독립 심사 2026-12-01)
        ChatLine told = new ChatLine(ChatMessage.CHARACTER, "응", "표정: 웃음\n지문: 괜히 창밖을 본다.");
        ChatLine plain = new ChatLine(ChatMessage.CHARACTER, "응", "표정: 웃음");
        ChatLine reaction = new ChatLine(ChatMessage.CHARACTER, "왔네.", "상황: 돌아왔다\n표정: 집중\n지문: 고개를 든다.");
        ChatLine greeting = new ChatLine(ChatMessage.CHARACTER, "왔냐.", "상황: 막 연결됐다\n표정: 집중");
        assertThat(MateScene.narrate(List.of())).isTrue();
        assertThat(MateScene.narrate(List.of(user("a")))).isTrue();
        assertThat(MateScene.narrate(List.of(greeting, user("a")))).isTrue(); // 첫마디(미리 쓴 대사)엔 지문이 없다
        assertThat(MateScene.narrate(List.of(user("a"), told))).isFalse();
        assertThat(MateScene.narrate(List.of(user("a"), told, user("b"), plain)))
                .isFalse();
        assertThat(MateScene.narrate(List.of(user("a"), told, user("b"), plain, user("c"), plain)))
                .isTrue();
        assertThat(MateScene.narrate(List.of(user("a"), told, user("b"), reaction)))
                .isFalse();
        assertThat(MateScene.narrate(List.of(user("a"), plain, user("b"), reaction, user("c"), plain)))
                .isFalse(); // 반응 지문이 최근 두 줄 안에 있다
        assertThat(MateScene.narrate(List.of(user("a"), reaction, user("b"), plain, user("c"), plain)))
                .isTrue();
        // 지문을 안 쓰는 턴은 스키마가 지문 칸을 빈 값으로 막는다 (칸을 빼면 모델이 지문을 말 칸에 밀어 넣었다, v5 1차 실제 키)
        // 답장 스키마는 후보 둘 {a, b} (ADR 0057): 안쪽은 하나짜리와 같은 모양. 반응은 하나(2인자)
        var two = MateScene.schema(CHAERIN, true, true);
        assertThat(two.path("properties").propertyNames()).containsExactly("a", "b");
        assertThat(two.path("properties").path("a")).isEqualTo(MateScene.schema(CHAERIN, true));
        assertThat(MateScene.schema(CHAERIN, true, false)).isEqualTo(MateScene.schema(CHAERIN, true));
        assertThat(MateScene.schema(CHAERIN, false)
                        .path("properties")
                        .path("narration")
                        .path("enum")
                        .valueStream()
                        .map(v -> v.asString())
                        .toList())
                .containsExactly("");
        assertThat(MateScene.schema(CHAERIN, true)
                        .path("properties")
                        .path("narration")
                        .has("enum"))
                .isFalse();
        // 빈 지문은 aside에 지문 줄이 없고 narration은 null
        MateScene.Reply r = MateScene.parse(
                "{\"expression\":\"웃음\",\"voice\":\"\",\"sound\":\"\",\"line\":\"응\",\"narration\":\"\"}");
        assertThat(r.narration()).isNull();
        assertThat(r.aside()).isEqualTo("표정: 웃음");
    }

    @Test
    void questionsAndEndingsAreCountedByCode() {
        // v5의 힌트 줄("이번 답: 묻지 않고 받는다" · "말끝을 바꾼다")은 v10에서 뺐다 (ADR 0057): 되묻기 · 말끝 반복은 정책의 후보 검사가 본다
        List<ChatLine> asking = List.of(
                user("a"), mate("왜?"), user("b"), mate("뭐 했는데?"), user("c"), mate("그래서?"), user("d"), mate("응."));
        assertThat(MateScene.card(CHAERIN, input("응", asking))).doesNotContain("이번 답");
        assertThat(MateScene.ending("됐어…!")).isEqualTo("됐어");
        assertThat(MateScene.ending("응.")).isEmpty();
        // 질문은 '?'만이 아니라 냐 · 니 · -ㄹ까 · -ㄹ래로 끝나는 말도 (되묻기 힌트 · 품질 '질문 끝'이 같은 셈, 독립 심사 2026-12-01).
        // "그러니까" · "뭐래" · "품절이래"(받침 ㄹ이 아님) · "아니" · 는데 · 지 · 나는 평서문에 흔해 안 센다
        for (String q : List.of("왔냐.", "뭐 하니", "갈까…", "너도 할래?", "밥은 먹었냐", "넌 어딘데?", "먹을래", "뭘까"))
            assertThat(PromptVars.isQuestion(q)).as(q).isTrue();
        for (String s :
                List.of("그러니까.", "아니.", "뭐래.", "품절이래.", "먹으래.", "뭐 하는데.", "됐지.", "그랬나.", "응", "", "당연하다니.", "믿으라니."))
            assertThat(PromptVars.isQuestion(s)).as(s).isFalse();
        assertThat(PromptVars.isQuestion(null)).isFalse();
    }

    @Test
    void memorySubjectBecomesTheName() {
        // 기억 · 로어북의 '사용자' → 상대 이름. 바로 붙은 조사는 받침에 맞춘다 (ADR 0053)
        assertThat(PromptVars.subject("사용자는 고2", "민수")).isEqualTo("민수는 고2");
        assertThat(PromptVars.subject("사용자는 고2", "채린")).isEqualTo("채린은 고2");
        assertThat(PromptVars.subject("사용자가 사용자를 사용자와", "민수")).isEqualTo("민수가 민수를 민수와");
        assertThat(PromptVars.subject("사용자가 사용자를 사용자와", "지연")).isEqualTo("지연이 지연을 지연과");
        assertThat(PromptVars.subject("사용자의 강아지 · 사용자한테", "지연")).isEqualTo("지연의 강아지 · 지연한테");
        assertThat(PromptVars.subject("사용자는", "Kerry")).isEqualTo("Kerry는"); // 한글이 아니면 받침 없는 것으로
        assertThat(PromptVars.subject("사용자는", "")).isEqualTo("는"); // 부르는 쪽이 name()으로 '너'를 준다
        assertThat(PromptVars.subject("날씨 얘기", "민수")).isEqualTo("날씨 얘기");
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
    void readsOnlyStructuredRepliesAndKeepsTheAsideShape() {
        // 답은 구조화 출력 JSON만 (ADR 0050 · 0054). 숨긴 칸은 예전 줄 모양이라 저장된 aside에서 지문을 다시 꺼낸다 (32 기록)
        MateScene.Reply r = MateScene.reply(
                result(
                        "{\"expression\":\"수줍음\",\"line\":\"뭐래.\\n…화면 상태 안 좋은가 보네.\",\"narration\":\"펜이 손에서 미끄러진다.\\n괜히 창밖을 본다.\"}"));
        assertThat(r.line()).isEqualTo("뭐래. …화면 상태 안 좋은가 보네.");
        assertThat(r.narration()).isEqualTo("펜이 손에서 미끄러진다. 괜히 창밖을 본다.");
        assertThat(r.emotion()).isEqualTo("수줍음");
        assertThat(r.aside()).isEqualTo("표정: 수줍음\n지문: 펜이 손에서 미끄러진다. 괜히 창밖을 본다.");
        assertThat(MateScene.narration(r.aside())).isEqualTo(r.narration());
        assertThat(MateScene.narration("표정: 기본")).isNull();
        assertThat(MateScene.narration(null)).isNull();
        // JSON이 아니거나 잘린 답(세 줄 글 · 맨 글 · 토큰 한도)은 예외: 부르는 쪽이 대체 대사로
        for (String bad : List.of("표정: 기본\n말: 그래서 뭐.", "그냥 대사만", "{\"expression\":\"기본\",\"line\":\"그 정도는", ""))
            org.assertj.core.api.Assertions.assertThatThrownBy(() -> MateScene.reply(result(bad)))
                    .as(bad)
                    .isInstanceOf(IllegalStateException.class);
        // 실험실에 붙여 넣은 글(parse): JSON이면 칸대로, 아니면 글 전체가 대사
        assertThat(MateScene.parse("{\"expression\":\"기본\",\"line\":\"왔냐.\",\"narration\":\"\"}")
                        .line())
                .isEqualTo("왔냐.");
        assertThat(MateScene.parse("그냥 대사만").line()).isEqualTo("그냥 대사만");
        // 스트리밍: line 칸이 시작되기 전엔 아무것도 안 나간다 (숨긴 칸 · 울타리 · 글만 온 때)
        assertThat(ReplyStream.partial("{\"expression\":\"기본\",")).isNull();
        assertThat(ReplyStream.partial("```json\n{\"expression\":\"기본\",\"line\":\"왜"))
                .isEqualTo("왜");
        assertThat(ReplyStream.partial("```")).isNull();
        assertThat(ReplyStream.partial("표정: 기본\n말: 왜")).isNull();
        assertThat(ReplyStream.partial("{\"expression\":\"기본\",\"line\":\"")).isEqualTo("");
        // 다음 턴 프롬프트에는 표정 · 지문 칸까지. 지문은 최근 3개 답에만, 그 앞은 표정 줄만 (오래된 소품을 되풀이하지 않게, ADR 0047)
        List<ChatLine> four = new java.util.ArrayList<>();
        four.add(user("a"));
        four.add(new ChatLine(ChatMessage.CHARACTER, "응", "표정: 웃음\n지문: 빨대를 문다."));
        for (String s : List.of("b", "c", "d")) {
            four.add(user(s));
            four.add(new ChatLine(ChatMessage.CHARACTER, "왜", "지문: 하품한다."));
        }
        List<com.capsule.dialogue.client.Llm.ChatTurn> turns = PromptVars.turns(four, 10);
        assertThat(turns.get(1).text()).isEqualTo("표정: 웃음\n말: 응");
        assertThat(turns.get(3).text()).isEqualTo("지문: 하품한다.\n말: 왜");
        assertThat(turns.getLast().text()).isEqualTo("지문: 하품한다.\n말: 왜");
    }

    @Test
    void aReplyCutAtTheTokenLimitKeepsItsFinishedSentences() {
        // 긴 설명이 토큰 한도에서 잘림 (개발 서버 12/1): 다 쓴 문장은 살리고, 쓰다 만 마지막 문장은 버린다
        String cut =
                "{\"voice\":\"[playfully]\",\"sound\":\"[pauses]\",\"lines\":[{\"expression\":\"집중\",\"line\":\"알았어, 핵심만 말할게.\"},"
                        + "{\"expression\":\"집중\",\"line\":\"지평선 안쪽은 r < 2M이야.\"},{\"expression\":\"집중\",\"line\":\"그러면 양변에";
        MateScene.Reply r =
                MateScene.reply(new com.capsule.dialogue.client.Llm.Result(cut, null, null, 0, "max_tokens", false));
        assertThat(r.sentences())
                .extracting(ChatOutcome.Line::content)
                .containsExactly("알았어, 핵심만 말할게.", "지평선 안쪽은 r < 2M이야.");
        assertThat(r.voice()).isEqualTo("[pauses], [playfully]");
        assertThat(r.aside()).isEqualTo("표정: 집중\n목소리: [pauses], [playfully]");
        // 지문 칸에서 잘렸으면 문장은 다 왔다
        assertThat(MateScene.cut("{\"lines\":[{\"expression\":\"웃음\",\"line\":\"응.\"}],\"narration\":\"빨대를")
                        .line())
                .isEqualTo("응.");
        // 첫 문장도 못 끝냈거나 한도가 아닌 이유로 깨진 답은 그대로 대체 대사로
        org.assertj.core.api.Assertions.assertThatThrownBy(
                        () -> MateScene.reply(new com.capsule.dialogue.client.Llm.Result(
                                "{\"lines\":[{\"expression\":\"집중\",\"line\":\"그러면",
                                null,
                                null,
                                0,
                                "max_tokens",
                                false)))
                .isInstanceOf(IllegalStateException.class);
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> MateScene.reply(result(cut)))
                .isInstanceOf(IllegalStateException.class);
    }

    static com.capsule.dialogue.client.Llm.Result result(String text) {
        return new com.capsule.dialogue.client.Llm.Result(text, null, null, 0, "end_turn", false);
    }

    /** v10 (ADR 0057): 소재는 '할 말 없을 때 한 줄'이 아니라 정책의 화제 전환 · 먼저 행동 사실 줄로 간다. 카드 자체는 소재를 넣지 않는다 */
    @Test
    void cardHasNoTopicLineOfItsOwn() {
        List<ChatLine> one = List.of(user("나 왔어"), mate("왔네."));
        List<ChatLine> quietTwice = List.of(user("나 왔어"), mate("왔네."), user("ㅇㅇ"), mate("…응."));
        for (String quiet : List.of("ㅇㅇ", "ㅋㅋㅋㅋ", "…", "아 심심해"))
            assertThat(MateScene.card(CHAERIN, input(quiet, quietTwice)))
                    .as(quiet)
                    .doesNotContain("꺼낼 만한", "이번 말");
        // 장면마다 소재가 넉넉하다 (정책이 안 쓴 것부터 고른다)
        CHAERIN.episodes().forEach(e -> assertThat(e.topics()).as(e.code()).hasSizeGreaterThanOrEqualTo(90));
        com.capsule.dialogue.dto.PolicyState st = new com.capsule.dialogue.dto.PolicyState();
        String picked =
                DialoguePolicy.material("initiate", st, CHAERIN.at("EP03").episode());
        assertThat(CHAERIN.at("EP03").episode().topics()).contains(picked);
        assertThat(DialoguePolicy.material("follow", st, CHAERIN.episode())).isNull();
        // 말투는 장면을 따른다 (친밀도 단계별 stageTones는 지움, ADR 0054)
        assertThat(CHAERIN.tone()).contains("아직 어색한 단계");
        assertThat(CHAERIN.at("EP03").tone()).contains("편한 친구");
        // 그 상황에서 하는 식(AI 질문 · 고백)은 카드가 아니라 늘 들어가는 규칙 (ADR 0047): 키워드로는 "너 혹시 AI 아니야?"를 놓쳤다
        String rules = MateScene.systemVars(CHAERIN, 1).get("rules");
        assertThat(rules).contains("AI냐고", "AI라는 것까지만", "고백하거나 연애 쪽으로", "연락처 · 주소 교환");
        assertThat(MateScene.card(CHAERIN, input("너 혹시 ai 아니야?", one))).doesNotContain("AI냐고");
        // 설정 카드는 그대로 키워드로, 키가 없는 다음 말에도 한 턴 더 남는다
        List<ChatLine> asked = List.of(user("딸기우유 좋아해?"), mate("…응."));
        assertThat(MateScene.card(CHAERIN, input("그렇구나", asked))).contains("최애 음료");
        // 카드는 소재만: 답 길이 · 피할 것 같은 지시는 넣지 않는다 (2026-11-29)
        assertThat(MateScene.card(CHAERIN, input("나 왔어", List.of())))
                .doesNotContain("이번 답")
                .doesNotContain("피할 것");
        // 메이트 자신의 답에 나온 낱말로는 카드를 넣지 않는다 (같은 소품을 되풀이하게 된다)
        List<ChatLine> echoed = List.of(user("나 왔어"), mate("왔네."), user("그냥 있었어"), mate("딸기우유 사 올걸."));
        assertThat(MateScene.card(CHAERIN, input("그러게 말이야", echoed))).doesNotContain("최애 음료");
        assertThat(MateScene.card(CHAERIN, input("딸기우유 좋아해?", one))).contains("최애 음료");
    }

    @Test
    void stripsStageDirections() {
        // *…*만 뗀다. 괄호는 지문 칸이 따로 있는 뒤로 "(진짜)" 같은 말이라 두는다 (ADR 0054)
        assertThat(MateScene.spoken("*펜을 돌리며* 뭐래. (진짜) 됐어.")).isEqualTo("뭐래. (진짜) 됐어.");
        assertThat(MateScene.spoken("*끄덕*")).isEqualTo("*끄덕*");
    }

    @Test
    void historyStartsWithAUserTurnEvenWhenTheMateSpokeFirst() {
        // 말 걸기(19 IDLE)가 대화의 첫 줄이면 "(연결됨)" 사용자 차례를 앞에 둔다: 메이트가 자기가 건 말을 안다 (ADR 0047)
        List<ChatLine> history = List.of(
                new ChatLine(ChatMessage.CHARACTER, "창틀에 축구공 또 맞았어.", "표정: 삐짐"),
                new ChatLine(ChatMessage.USER, "9번이 누군데?"),
                new ChatLine(ChatMessage.CHARACTER, "축구부 주장.", "표정: 집중\n지문: 창밖을 본다."),
                new ChatLine(ChatMessage.USER, "ㅇㅇ"),
                new ChatLine(ChatMessage.CHARACTER, "뭐야 그 반응은.", "표정: 삐짐\n지문: 펜을 돌린다."));
        List<com.capsule.dialogue.client.Llm.ChatTurn> turns = PromptVars.turns(history, 10);
        assertThat(turns).hasSize(6);
        assertThat(turns.get(0).role()).isEqualTo("user");
        assertThat(turns.get(0).text()).isEqualTo(PromptVars.CONNECTED);
        assertThat(turns.get(1).text()).startsWith("표정: 삐짐\n말: 창틀에");
        // 지문은 최근 3개 메이트 답에만 남는다
        assertThat(turns.get(3).text()).isEqualTo("표정: 집중\n지문: 창밖을 본다.\n말: 축구부 주장.");
        // 캐시 지점은 끝에서 네 번째 메이트 턴 (최근 셋은 지문이 들어가 다음 턴에 달라질 수 있다). 메이트 턴이 그보다 적으면 없음
        PromptVars.cacheHistory(turns);
        assertThat(turns).noneMatch(com.capsule.dialogue.client.Llm.ChatTurn::cache);
        List<ChatLine> longer = new java.util.ArrayList<>(history);
        for (int i = 0; i < 3; i++) {
            longer.add(new ChatLine(ChatMessage.USER, "말 " + i));
            longer.add(new ChatLine(ChatMessage.CHARACTER, "답 " + i, "표정: 집중\n지문: 펜을 든다."));
        }
        List<com.capsule.dialogue.client.Llm.ChatTurn> cached = PromptVars.turns(longer, 30);
        PromptVars.cacheHistory(cached);
        assertThat(cached.stream()
                        .filter(com.capsule.dialogue.client.Llm.ChatTurn::cache)
                        .toList())
                .singleElement()
                .extracting(t -> t.text())
                .isEqualTo("표정: 삐짐\n말: 뭐야 그 반응은."); // 끝에서 네 번째 메이트 턴, 지문 없음
    }

    @Test
    void reactionLinesCarryWhatHappenedAsAUserTurn() {
        // 19 반응 대사의 숨긴 칸 첫 줄 "상황: …"은 반응을 만들 때처럼 "(방금 일어난 일: …)" 사용자 차례로 앞에 놓인다
        List<ChatLine> history = List.of(
                new ChatLine(ChatMessage.USER, "잠깐만"),
                new ChatLine(ChatMessage.CHARACTER, "어디 가?", "상황: 자리를 비웠다\n표정: 삐짐"),
                new ChatLine(ChatMessage.CHARACTER, "왔네.", "상황: 돌아왔다\n표정: 집중\n지문: 고개를 든다."),
                new ChatLine(ChatMessage.USER, "화장실 갔다 옴"));
        List<com.capsule.dialogue.client.Llm.ChatTurn> turns = PromptVars.turns(history, 10);
        assertThat(turns)
                .extracting(com.capsule.dialogue.client.Llm.ChatTurn::text)
                .containsExactly(
                        "잠깐만",
                        PromptVars.SITUATION_PREFIX + "자리를 비웠다)",
                        "표정: 삐짐\n말: 어디 가?",
                        PromptVars.SITUATION_PREFIX + "돌아왔다)",
                        "표정: 집중\n지문: 고개를 든다.\n말: 왔네.",
                        "화장실 갔다 옴");
        // 말 걸기가 첫 줄이면 "(연결됨)" 대신 상황 차례가 앞에 선다
        List<com.capsule.dialogue.client.Llm.ChatTurn> first =
                PromptVars.turns(List.of(new ChatLine(ChatMessage.CHARACTER, "졸아?", "상황: 한동안 조용하다")), 10);
        assertThat(first)
                .extracting(com.capsule.dialogue.client.Llm.ChatTurn::text)
                .containsExactly(PromptVars.SITUATION_PREFIX + "한동안 조용하다)", "졸아?");
    }

    @Test
    void keywordlessMemoriesRecallByTheirWords() {
        // 키워드 없이 저장된 EVENT는 내용의 낱말로 떠오른다 (ADR 0047). PROFILE은 늘 들어가므로 recalled에 없다
        List<Note> notes = List.of(
                new Note("EVENT", "사용자는 11/30 면접 봄", List.of(), 2), new Note("PROFILE", "사용자는 디자이너", List.of(), 3));
        assertThat(MateScene.recalled(notes, "면접 어떻게 됐냐고? 망했어"))
                .extracting(Note::content)
                .containsExactly("사용자는 11/30 면접 봄");
        assertThat(MateScene.recalled(notes, "사용자는 누구야")).isEmpty(); // 주어 · 날짜는 낱말이 아니다
        assertThat(MateScene.words("사용자는 11/30 면접 봄")).containsExactly("면접");
    }

    @Test
    void connectedTurnOnlyWhenTheWholeConnectionFits() {
        // 창이 밀려 앞이 잘렸으면(대화 중간) 앞쪽 메이트 말을 버린다: 중간에 "(연결됨)"이 끼면 다시 인사한다
        List<ChatLine> history = new java.util.ArrayList<>();
        history.add(new ChatLine(ChatMessage.CHARACTER, "졸아?", "표정: 하품"));
        for (int i = 0; i < 20; i++) {
            history.add(new ChatLine(ChatMessage.USER, "말 " + i));
            history.add(new ChatLine(ChatMessage.CHARACTER, "답 " + i, "표정: 집중"));
        }
        assertThat(PromptVars.turns(history, 100).get(0).text()).isEqualTo(PromptVars.CONNECTED);
        List<com.capsule.dialogue.client.Llm.ChatTurn> slid = PromptVars.turns(history, 30);
        assertThat(slid.get(0).role()).isEqualTo("user");
        assertThat(slid).noneMatch(t -> t.text().equals(PromptVars.CONNECTED));
        // 창은 limit/3 줄 단위로만 밀린다: 41줄이면 앞 20줄을 잘라 21줄 (매 턴 한 줄씩 밀리면 캐시 접두사가 매번 달라진다)
        assertThat(PromptVars.window(history, 30))
                .hasSize(21)
                .first()
                .extracting(ChatLine::content)
                .isEqualTo("답 9");
        assertThat(PromptVars.window(history.subList(0, 31), 30)).hasSize(21);
        assertThat(PromptVars.window(history.subList(0, 40), 30)).hasSize(30);
        assertThat(PromptVars.window(history.subList(0, 7), 6)).hasSize(5); // 반응 창(6)은 2줄 단위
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
