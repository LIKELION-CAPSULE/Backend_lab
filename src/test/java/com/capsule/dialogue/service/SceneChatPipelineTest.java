package com.capsule.dialogue.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.capsule.dialogue.config.CharacterContentSeeder;
import com.capsule.dialogue.dto.CharacterContent;
import java.util.List;
import org.junit.jupiter.api.Test;

/** 답장 · 반응이 같이 쓰는 도우미: 고정 블록 변수, 반응 카드, 로어북 키 (DB 없이, 채린 처음 값으로). 답 읽기는 MateSceneTest */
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
        String card = ReactionWriter.card("민수", null, List.of("지금 너는 창틀에 축구공이 또 맞았다"));
        // 지시 줄("이번 말: …")은 없다 (v10, ADR 0056): 정책이 준 사실 줄만
        assertThat(card)
                .contains("상대: 민수")
                .contains("지금 너는 창틀에 축구공이 또 맞았다\n")
                .contains("화면 너머로 본 일")
                .doesNotContain("이번 말");
        assertThat(card)
                .doesNotContain("<지난 만남")
                .doesNotContain("오늘:")
                .doesNotContain("말투 예시")
                .doesNotContain("피할 것")
                .doesNotContain("한두 문장")
                .doesNotContain("다그치");
        assertThat(ReactionWriter.card("민수", "지난번엔 과제 얘기", List.of())).contains("<지난 만남들>\n지난번엔 과제 얘기");
        // 말 걸기는 정책의 사실 줄(먼저 행동 · 넘겨진 질문)만, 지시 줄은 없다 (v10)
        assertThat(ReactionWriter.card("민수", null, List.of("네가 물은 '뭐 해?'에 상대는 아직 아무 말이 없다.", "지금 너는 의자를 올린다")))
                .contains("네가 물은 '뭐 해?'에 상대는 아직 아무 말이 없다.\n지금 너는 의자를 올린다\n")
                .doesNotContain("방금 일어난 일에 한마디");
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
        // 실험실 메모(expressionGuide): 표정 목록 순서 그대로, 실험실 저장 사본에도 남는다
        assertThat(CHAERIN.expressionChoices().keySet()).containsExactlyElementsOf(CHAERIN.expressions());
        assertThat(CHAERIN.expressionChoices().get("수줍음")).contains("칭찬");
        assertThat(CHAERIN.withVersion(1).expressionGuide()).isEqualTo(CHAERIN.expressionGuide());
    }
}
