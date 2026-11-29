package com.capsule.dialogue.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.capsule.dialogue.config.CharacterContentSeeder;
import com.capsule.dialogue.dto.CharacterContent;
import com.capsule.dialogue.dto.CharacterContent.Episode;
import com.capsule.dialogue.dto.CharacterQuality;
import com.capsule.dialogue.dto.CharacterQuality.Case;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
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
                CHAERIN.stageTones(),
                CHAERIN.studyStyle(),
                CHAERIN.breakStyle(),
                CHAERIN.lines(),
                CHAERIN.samples(),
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
        List<String> samples = List.of("창밖. 축구부 애들 또 공 넘겼어. 저거 오늘만 세 번째야.", "뭐래.");
        QualityService.Row good = QualityService.row(
                "장면",
                List.of("교실이야.", "뭐래.", "펜 돌리는 중.", "딸기우유 품절이래.", "넌 뭐 해?"),
                List.of("교실"),
                List.of("카페"),
                samples,
                new BigDecimal("8.0"),
                null,
                null);
        assertThat(good.fails()).isEmpty(); // 짧은 예시("뭐래.")가 겹친 건 베낀 걸로 안 센다

        QualityService.Row bad = QualityService.row(
                "장면",
                List.of("*웃으며* 카페야. 넌 어디야?", "창밖. 축구부 애들 또 공 넘겼어. 저거 오늘만 세 번째야.", "그래? ㅠㅠ\n\n왜?", "뭐 해?", "진짜?"),
                List.of("교실"),
                List.of("카페"),
                samples,
                new BigDecimal("5.0"),
                null,
                null);
        assertThat(bad.fails()).hasSize(8); // 질문 · 지문 · 이모티콘 · 베끼기 · 줄바꿈 · 장면 말 없음 · 다른 장면 · 심사
    }
}
