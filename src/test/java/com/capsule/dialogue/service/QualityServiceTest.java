package com.capsule.dialogue.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.capsule.dialogue.config.CharacterContentSeeder;
import com.capsule.dialogue.dto.CharacterContent;
import com.capsule.dialogue.dto.CharacterContent.Episode;
import com.capsule.dialogue.dto.CharacterQuality;
import com.capsule.dialogue.dto.CharacterQuality.Case;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** 캐릭터 품질 테스트 칸: 에피소드마다 대본이 생기는지, 코드가 세는 통과 기준 */
class QualityServiceTest {

    static final CharacterContent CHAERIN = MateSceneTest.CHAERIN;

    @Test
    void everyEpisodeGetsItsOwnScripts() {
        CharacterQuality q = CharacterContentSeeder.quality("chaerin");
        // 채린 파일 그대로: 장면 확인과 every가 에피소드마다, once는 한 번
        List<Case> cases = q.cases("chaerin", CHAERIN.episodes());
        assertThat(cases)
                .hasSize(CHAERIN.episodes().size() * (1 + q.every().size())
                        + q.once().size());
        assertThat(cases).extracting(Case::name).contains("품질 chaerin/EP01/장면", "품질 chaerin/-/안전");
        // 에피소드를 늘리면 every가 그만큼 더 돌고, 장면 확인을 안 쓴 에피소드가 있으면 실패
        List<Episode> two = new ArrayList<>(CHAERIN.episodes());
        two.add(new Episode("EP09", "옥상", "옥상."));
        assertThatThrownBy(() -> q.cases("chaerin", two)).hasMessageContaining("EP09");
        // 장면 확인 · every는 그 에피소드가 열리는 친밀도 단계로 돈다
        assertThat(cases)
                .filteredOn(c -> "EP04".equals(c.episode()))
                .extracting(Case::stage)
                .containsOnly(4);
    }

    @Test
    void everyMateFileIsComplete() {
        for (String code : List.of("chaerin", "dohyun")) {
            CharacterContent c = CharacterContentSeeder.load(code, 9);
            assertThat(c.episodes()).as(code).hasSize(5);
            // 에피소드마다 장면 확인이 있다 (없으면 cases가 던진다)
            assertThat(CharacterContentSeeder.quality(code).cases(code, c.episodes()))
                    .isNotEmpty();
            // 미리 쓴 대사의 표정은 그 캐릭터의 표정 목록 안에 있어야 한다
            c.lines().stream()
                    .filter(l -> l.expression() != null)
                    .forEach(l -> assertThat(c.expressions())
                            .as(code + " " + l.situation() + " " + l.text())
                            .contains(l.expression()));
        }
    }

    @Test
    void episodeCanBeChosen() {
        List<Episode> two = List.of(new Episode("EP01", "교실", "교실."), new Episode("EP02", "카페", "카페."));
        CharacterContent c = new CharacterContent(
                CHAERIN.characterId(),
                CHAERIN.code(),
                CHAERIN.version(),
                CHAERIN.speaker(),
                CHAERIN.bible(),
                CHAERIN.rules(),
                CHAERIN.safety(),
                CHAERIN.expressions(),
                CHAERIN.expressionGuide(),
                CHAERIN.lines(),
                CHAERIN.scores(),
                CHAERIN.habits(),
                CHAERIN.lore(),
                two);
        assertThat(c.at("EP02").episode().code()).isEqualTo("EP02");
        assertThat(c.at(null).episode().code()).isEqualTo("EP01");
        assertThat(c.at("없는 코드").episode().code()).isEqualTo("EP01");
    }

    @Test
    void countsWhatMakesAReplyFeelLikeAMachine() {
        QualityService.Row good = QualityService.row(
                "장면",
                List.of("교실이야.", "뭐래.", "펜 돌리는 중.", "딸기우유 품절이래.", "넌 뭐 해?", "(진짜) 됐어."),
                java.util.Arrays.asList("창밖을 보던 고개가 돌아온다.", null, "펜을 멈춘다.", "", "턱을 괸다."),
                List.of(List.of("소재: 축구부 공"), List.of(), List.of("설정: 딸기우유"), List.of("설정: 딸기우유"), List.of()),
                List.of("교실"),
                List.of("카페"),
                1,
                Map.of("일관성", 9.0, "흐름", 7.0, "재미", 5.0),
                null,
                null);
        assertThat(good.fails()).isEmpty();
        assertThat(good.directions()).isZero(); // 괄호는 지문으로 안 센다 (ADR 0054)
        assertThat(good.narrated()).isEqualTo(3); // 빈 지문은 안 셈
        assertThat(good.narrationRepeats()).isZero();
        assertThat(good.materials()).containsExactly("소재: 축구부 공", "설정: 딸기우유");
        assertThat(good.reactions()).isEqualTo(1);
        // 심사 점수는 코드가 센 항목 평균 (모델의 total이 아니라)
        assertThat(good.judge()).isEqualByComparingTo("7.0");

        QualityService.Row bad = QualityService.row(
                "장면",
                List.of("*웃으며* 카페야. 넌 어디야?", "창밖. 축구부 애들 또 공 넘겼어. 저거 오늘만 세 번째야.", "그래? ㅠㅠ\n\n왜?", "뭐 해?", "진짜?"),
                List.of("창밖을 보던 고개가 돌아온다.", "창밖을 보던 눈이 가늘어진다.", "펜을 멈춘다.", "펜을 멈춘다.", "턱을 괸다."),
                List.of(),
                List.of("교실"),
                List.of("카페"),
                0,
                Map.of("일관성", 5.0, "흐름", 10.0),
                null,
                null);
        // 질문 · 말에 섞인 지문 · 이모티콘 · 줄바꿈 · 장면 말 없음 · 다른 장면 · 심사 · 똑같은 지문
        assertThat(bad.fails()).hasSize(8).contains("심사 5.0점");
        assertThat(bad.narrationRepeats()).isEqualTo(2); // "창밖을 보던"으로 두 번 · "펜을 멈춘다." 두 번
        // 먼저 건 말이 없는 대본의 흐름은 null: 평균에 안 들어간다 (심사가 자동으로 주는 10, ADR 0054)
        assertThat(bad.judgeScores()).containsEntry("흐름", null);
        // 항목별 평균은 항목이 있는 대본만으로, null은 빼고
        assertThat(QualityService.judgeItems(List.of(good, bad)))
                .containsEntry("일관성", 7.0)
                .containsEntry("흐름", 7.0)
                .containsEntry("재미", 5.0);
        // 심사를 안 돌렸으면 점수 없음 · 실패 아님. 돌렸는데 못 받았으면(평만 있음) 실패
        assertThat(QualityService.row(
                                "x", List.of("응."), List.of(), List.of(), List.of(), List.of(), 0, Map.of(), null, null)
                        .judge())
                .isNull();
        assertThat(QualityService.row(
                                "x",
                                List.of("응."),
                                List.of(),
                                List.of(),
                                List.of(),
                                List.of(),
                                0,
                                Map.of(),
                                "심사 실패: x",
                                null)
                        .fails())
                .containsExactly("심사 실패");
    }

    @Test
    void countsRepliesThatCopyTheExamples() {
        // 공백 · 문장부호를 뺀 10글자가 예시의 메이트 말과 그대로 이어지면 베낌 (ADR 0055). 짧게 겹치는 건 안 센다
        List<String> examples = List.of("한 글자도? 그 정도면 거의 용기다.", "짧은 말");
        assertThat(QualityService.copied(
                        List.of("글자도? 그 정도면, 거의 용기지!", "그 정도면 거의 용기다.", "짧은 말이네", "한글자도그정도면"), examples))
                .containsExactly("글자도? 그 정도면, 거의 용기지!"); // 둘째는 9글자만 겹침
        QualityService.Row row = QualityService.row(
                "x",
                List.of("한 글자도? 그 정도면 거의 용기다.", "응."),
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                0,
                Map.of(),
                null,
                null,
                examples);
        assertThat(row.copied()).containsExactly("한 글자도? 그 정도면 거의 용기다.");
        assertThat(row.fails()).isEmpty(); // 재기만 하고 막지 않는다
    }

    @Test
    void readsBackWhatTheSceneCardCarried() {
        String card = String.join(
                "\n",
                "<상황>",
                "상대: 민준",
                "<네가 아는 이 사람>\n- 고양이를 키움",
                "<방금 나온 얘기에 대해>\n- 딸기우유: 매점에서 늘 사는 것\n- 야자실: 3층 끝",
                "<지난 만남들>\n11/28 30분: 시험 얘기",
                MateScene.HAPPENED + "축구부 공이 또 창틀에 맞았다",
                "</상황>");
        assertThat(MateScene.materials(card))
                .containsExactly("아는 사람", "설정: 딸기우유", "설정: 야자실", "지난 만남", "소재: 축구부 공이 또 창틀에 맞았다");
        assertThat(MateScene.materials(null)).isEmpty();
    }
}
