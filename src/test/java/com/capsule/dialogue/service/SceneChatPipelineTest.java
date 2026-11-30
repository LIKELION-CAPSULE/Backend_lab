package com.capsule.dialogue.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.capsule.dialogue.client.Llm;
import com.capsule.dialogue.client.LlmJson;
import com.capsule.dialogue.config.CharacterContentSeeder;
import com.capsule.dialogue.dto.CharacterContent;
import java.util.List;
import org.junit.jupiter.api.Test;

/** 답장 · 반응이 같이 쓰는 도우미: 고정 블록 변수, 반응 예시 · 카드, 말버릇, 답 글 꺼내기 (DB 없이, 채린 처음 값으로) */
class SceneChatPipelineTest {

    static final CharacterContent CHAERIN = CharacterContentSeeder.load("chaerin", 1);

    @Test
    void fixedBlockCarriesThisScenesTone() {
        // 말투는 지금 에피소드의 tone이 정한다 (다 열린 뒤 EP01을 고르면 EP01 말투)
        assertThat(MateScene.systemVars(CHAERIN, 1).get("relation")).contains("아직 어색한 단계");
        assertThat(MateScene.systemVars(CHAERIN.at("EP05"), 5).get("relation")).contains("가장 편한 친구");
        // 상태 변화 예시는 답장 블록에 없다 (상태 반응 카드에 그 상황 것만)
        assertThat(MateScene.systemVars(CHAERIN, 1)).doesNotContainKey("events");
    }

    @Test
    void reactionCardIsFactsOnly() {
        // 말투 예시 · 관계 설명 · 피할 말버릇은 없다 (ADR 0047): 관계는 답장과 같은 고정 블록(mate.system)에, 앞 반응 대사는 대화에
        String card = ReactionWriter.card("민수", null, null);
        assertThat(card).contains("상대: 민수").contains("한두 문장").contains("방금 일어난 일");
        assertThat(card)
                .doesNotContain("<지난 만남")
                .doesNotContain("오늘:")
                .doesNotContain("말투 예시")
                .doesNotContain("피할 것");
        assertThat(ReactionWriter.card("민수", "지난번엔 과제 얘기", null)).contains("<지난 만남들 (최근 것이 아래)>\n지난번엔 과제 얘기");
        // 말 걸기는 '이번 말' 줄 대신 꺼낼 얘기
        assertThat(ReactionWriter.card("민수", null, "이번 말: 꺼낼 얘기"))
                .contains("이번 말: 꺼낼 얘기")
                .doesNotContain("한두 문장");
    }

    @Test
    void singleCharacterKeysOnlyMatchWholeWords() {
        // 한 글자 키는 홀로 선 낱말이거나 조사가 붙었을 때만: '공부' · '집중' · '준비' · '책임'에 걸리지 않는다 (ADR 0047)
        assertThat(CharacterContent.hit(List.of("공"), "공 날아왔어")).isTrue();
        assertThat(CharacterContent.hit(List.of("공"), "공이 또 창문에 맞았어")).isTrue();
        assertThat(CharacterContent.hit(List.of("공"), "공부해야 돼")).isFalse();
        assertThat(CharacterContent.hit(List.of("집"), "집에 가고 싶다")).isTrue();
        assertThat(CharacterContent.hit(List.of("집"), "집중이 안 돼")).isFalse();
        assertThat(CharacterContent.hit(List.of("비"), "비 와?")).isTrue();
        assertThat(CharacterContent.hit(List.of("비"), "준비 다 했어")).isFalse();
        assertThat(CharacterContent.hit(List.of("쌤"), "감독 쌤 온다")).isTrue();
        // 두 글자부터는 전처럼 부분 일치 (공백 · 대소문자 무시)
        assertThat(CharacterContent.hit(List.of("딸기 우유"), "딸기우유 먹고 싶다")).isTrue();
        assertThat(CharacterContent.hit(List.of("GPT"), "gpt가 더 낫던데")).isTrue();
    }

    @Test
    void loreCardsOnlyWhenTheUserBringsThemUp() {
        // 띄어쓰기 · 영문 대소문자 없이 걸리고, 걸린 카드만
        assertThat(CHAERIN.loreFor("딸 기 우 유 좋아해?", 3))
                .extracting(CharacterContent.Lore::title)
                .containsExactly("좋아하는 것 · 싫어하는 것");
        assertThat(CHAERIN.loreFor("오늘 날씨 좋다", 3)).isEmpty();
        // 실험실에서 keys 없이 저장한 카드도 대화를 깨지 않는다
        assertThat(new CharacterContent.Lore("빈 카드", null, "x").keys()).isEmpty();
    }

    @Test
    void expressionChoicesFollowTheListWithTheGuide() {
        // 결정 모델 보기: 표정 목록 순서 그대로
        assertThat(CHAERIN.expressionChoices().keySet()).containsExactlyElementsOf(CHAERIN.expressions());
        assertThat(CHAERIN.expressionChoices().get("수줍음")).contains("칭찬");
        assertThat(CHAERIN.withVersion(1).expressionGuide()).isEqualTo(CHAERIN.expressionGuide());
    }

    @Test
    void replyLengthLine() {
        // 공통 프롬프트(SIMPLE)의 답 길이 (운영 설정 reply-min-sentences ~ max)
        assertThat(SceneChatPipeline.length(2, 4)).isEqualTo("2~4문장 안팎으로 답한다.");
        assertThat(SceneChatPipeline.length(3, 3)).isEqualTo("3문장 안팎으로 답한다.");
    }

    @Test
    void brokenReplyJsonGoesToTheFallbackLine() {
        // 맨 글은 그대로 답장, 온전한 JSON은 꺼낸다
        assertThat(SceneChatPipeline.replyJson(result("그 정도는 알아.", "end_turn"))).isNull();
        assertThat(LlmJson.str(SceneChatPipeline.replyJson(result("{\"reply\":\"뭐.\",\"emotion\":\"기본\"}", "end_turn"))
                        .path("reply")))
                .isEqualTo("뭐.");
        // 앞이 잘린 JSON · 토큰 한도로 잘린 답은 깨진 것 → 부르는 쪽이 대체 대사로
        assertThatThrownBy(() -> SceneChatPipeline.replyJson(result("…됐어.\",\"emotion\":\"기본\"}", "end_turn")))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> SceneChatPipeline.replyJson(result("{\"reply\":\"그 정도는", "max_tokens")))
                .isInstanceOf(IllegalStateException.class);
        // 맨 글 속 낱말 "emotion"이나 { 로 시작하는 수식은 깨진 JSON이 아니다: 그대로 대사
        assertThat(SceneChatPipeline.spoken(result("\"emotion\"은 감정이야. 외워.", "end_turn")))
                .isEqualTo("\"emotion\"은 감정이야. 외워.");
        assertThat(SceneChatPipeline.spoken(result("{1, 2}부터 봐. 그게 집합이야.", "end_turn")))
                .isEqualTo("{1, 2}부터 봐. 그게 집합이야.");
        assertThat(SceneChatPipeline.spoken(result("{\"reply\":\"뭐.\",\"emotion\":\"기본\"}", "end_turn")))
                .isEqualTo("뭐.");
        assertThatThrownBy(() -> SceneChatPipeline.spoken(result("  ", "end_turn")))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void replyWrittenAsTextBeforeTheEmotionJsonIsKept() {
        String text = "그걸 이제 했어? …뭐, 하긴 했네.{\"emotion\":\"웃음\"}";
        assertThat(SceneChatPipeline.replyText(text, LlmJson.objectIn(text))).isEqualTo("그걸 이제 했어? …뭐, 하긴 했네.");
        String ok = "{\"reply\":\"왔냐.\",\"emotion\":\"기본\"}";
        assertThat(SceneChatPipeline.replyText(ok, LlmJson.objectIn(ok))).isEqualTo("왔냐.");
    }

    @Test
    void reactionAcceptsPlainTextAndContentKey() {
        // 공통 반응 프롬프트(설정 없는 캐릭터): 맨 글 · {"content"} 둘 다 받는다
        assertThat(ReactionWriter.parse(result("좋아, 다시 하자.", "stop"), e -> e))
                .isEqualTo(new com.capsule.dialogue.dto.ReactionLine("좋아, 다시 하자.", null));
        assertThat(ReactionWriter.parse(result("{\"content\":\"왔네.\",\"emotion\":\"웃음\"}", "stop"), e -> e))
                .isEqualTo(new com.capsule.dialogue.dto.ReactionLine("왔네.", "웃음"));
        assertThatThrownBy(() -> ReactionWriter.parse(result("{\"reply\":\"좋아, 다시", "length"), e -> e))
                .isInstanceOf(IllegalStateException.class);
    }

    static Llm.Result result(String text, String stopReason) {
        return new Llm.Result(text, null, null, 0, stopReason, false);
    }
}
