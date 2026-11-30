package com.capsule.dialogue;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.capsule.TestcontainersConfiguration;
import com.capsule.dialogue.client.LlmJson;
import com.capsule.dialogue.config.CharacterContentSeeder;
import com.capsule.dialogue.dto.CharacterContent;
import com.capsule.dialogue.repository.CharacterContentRepository;
import com.capsule.dialogue.service.CharacterContents;
import java.time.Instant;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

/** 캐릭터 설정이 DB에 있고(처음 값 = characters/chaerin · dohyun), 대사가 그 데이터로만 돈다 (ADR 0022 결정 15) */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
class CharacterContentTest {

    static final String API = "/internal/llm-lab/api/characters";

    @Autowired
    CharacterContents contents;

    @Autowired
    MockMvc mvc;

    @Autowired
    CharacterContentRepository repository;

    @Autowired
    CharacterContentSeeder seeder;

    @Autowired
    com.capsule.dialogue.service.EpisodeService episodes;

    @Test
    void matesAreSeededIntoTheDatabaseByName() {
        // 캐릭터 1 = 채린, 2 = 서도현 (content 시드 이름 = profile.yml characterName, 2026-11-29)
        CharacterContent c = contents.find(1).orElseThrow();
        assertThat(c.code()).isEqualTo("chaerin");
        assertThat(c.safety()).isEqualTo(CharacterContent.MINOR);
        // 표정 = 모델 표정 파일 8개 이름 그대로 (2026-11-29)
        assertThat(c.expressions()).containsExactly("삐짐", "행복", "경멸", "하품", "화남", "웃음", "수줍음", "집중");
        assertThat(c.expressionGuide()).containsKeys("웃음", "수줍음"); // 결정 모델 보기 설명이 DB까지 간다
        assertThat(c.episodes()).hasSize(5);
        // 목소리 태그 (ADR 0045): DB까지 가서 이름 → 태그로 찾힌다
        assertThat(c.voice().delivery().size() + c.voice().sounds().size()).isBetween(30, 40);
        assertThat(c.voice().pick("피식, 속삭임")).isEqualTo(new CharacterContent.Voice.Picked("[whispers]", "[chuckles]"));
        assertThat(contents.find(2).orElseThrow().code()).isEqualTo("dohyun");
    }

    @Test
    void theLabVoiceTabReadsWithTheMatesTagsAndSaysWhatIsMissing() throws Exception {
        // 실험실 음성 (ADR 0045): 메이트 답 원문의 말 · 목소리 줄을 그 메이트 태그로. 가짜 공급자라 비용 없음
        mvc.perform(post("/internal/llm-lab/api/voice/speak")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"provider": "fake", "characterId": 1,
                                 "raw": "표정: 웃음\\n목소리: 피식, 속삭임\\n지문: 고개를 든다.\\n말: 왔어?"}"""))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.tags").value("[chuckles] [whispers]"))
                .andExpect(jsonPath("$.sent").value("왔어?"))
                .andExpect(jsonPath("$.audio").isNotEmpty())
                .andExpect(jsonPath("$.error").doesNotExist());
        // 테스트 환경엔 ElevenLabs 키가 없다: 500이 아니라 이유를 돌려준다
        mvc.perform(post("/internal/llm-lab/api/voice/speak")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"provider\": \"elevenlabs\", \"text\": \"왔어?\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.error").value(org.hamcrest.Matchers.containsString("ELEVENLABS_API_KEY")));
        mvc.perform(get("/internal/llm-lab/api/voice/characters/1"))
                .andExpect(jsonPath("$.delivery[0].name").value("속삭임"));
    }

    @Test
    void episodeStaysForTheConnectionAndChangesOnTheNextOne() {
        // 연결 중에 친밀도가 올라도 그 연결은 처음 정한 장면 그대로, 다음 연결부터 새 장면 (2026-11-29)
        assertThat(episodes.forConnection(900001, 77, 1, 1)).isEqualTo("EP01");
        assertThat(episodes.forConnection(900001, 77, 1, 5)).isEqualTo("EP01");
        assertThat(episodes.forConnection(900002, 77, 1, 5)).isEqualTo("EP05");
        assertThat(episodes.forConnection(900003, 77, 999, 5)).isNull(); // 설정 없는 캐릭터
    }

    @Test
    void scriptedLinesRotateInOrder() {
        String session = "rotation-test";
        // 단계 1의 GREETING은 PM 대사 2줄: 순서대로 돈다. 단계 5는 단계 5 묶음
        String first = contents.next(1, "GREETING", null, 1, session, "민수")
                .orElseThrow()
                .content();
        String second = contents.next(1, "GREETING", null, 1, session, "민수")
                .orElseThrow()
                .content();
        String third = contents.next(1, "GREETING", null, 1, session, "민수")
                .orElseThrow()
                .content();
        assertThat(first).isNotEqualTo(second);
        assertThat(third).isEqualTo(first);
        assertThat(contents.next(1, "GREETING", null, 5, session, "민수")
                        .orElseThrow()
                        .content())
                .startsWith("…아, 연결됐네.");
        // 강도 칸(AWAY_2)이 없으면 기본 칸(AWAY), 없는 상황은 빈 값 (공통 고정 대사로)
        assertThat(contents.next(1, "AWAY_2", "AWAY", 1, session, "민수")
                        .orElseThrow()
                        .content())
                .isIn("어디 가?", "말도 없이 가네. 뭐, 다녀와.");
        assertThat(contents.next(1, "NO_SUCH", null, 1, session, "민수")).isEmpty();
        assertThat(contents.next(1, "REPLY_FALLBACK", null, 1, session, "민수")
                        .orElseThrow()
                        .content())
                .isEqualTo("…응? 잠깐 딴생각했어. 다시 말해 봐.");
    }

    @Test
    void labPreviewsMemoryDecisionWithoutSaving() throws Exception {
        // Fake 결정 모델은 첫 보기(무시)를 고른다. 개인정보 숫자는 묻지도 않는다
        String body = "{\"kind\":\"memory\",\"characterId\":1,\"message\":\"나 이번 달 토익 800 목표야\","
                + "\"config\":{\"facts\":[\"사용자는 밤에 공부가 잘 됨\"]}}";
        mvc.perform(post("/internal/llm-lab/api/playground")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].output.choice").value("NOOP"));
        mvc.perform(post("/internal/llm-lab/api/playground")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body.replace("토익 800 목표야", "번호 010-1234-5678")))
                .andExpect(jsonPath("$[0].output.choice").value(org.hamcrest.Matchers.startsWith("SKIPPED")));
    }

    @Test
    void labCanEditAndReseedWithoutCodeChanges() throws Exception {
        String json = mvc.perform(get(API + "/1/content"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.speaker").value("채린"))
                .andReturn()
                .getResponse()
                .getContentAsString();
        CharacterContent c = LlmJson.read(json, CharacterContent.class);
        CharacterContent edited = withBible(c, c.bible() + "\n- 실험: 모든 문장을 '흠'으로 끝낸다.");
        mvc.perform(put(API + "/1/content")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(LlmJson.write(edited.withVersion(999))))
                .andExpect(status().isOk());
        assertThat(contents.find(1).orElseThrow().bible()).endsWith("'흠'으로 끝낸다.");
        assertThat(contents.find(1).orElseThrow().version()).isEqualTo(c.version()); // 실험실 저장은 버전을 바꾸지 않는다

        mvc.perform(get(API + "/1/content/source"))
                .andExpect(jsonPath("$.code").value("chaerin"))
                .andExpect(jsonPath("$.fileVersion").value(c.version()))
                .andExpect(jsonPath("$.labEditedAt").isNotEmpty());

        mvc.perform(post(API + "/reseed/chaerin")).andExpect(status().isOk());
        assertThat(contents.find(1).orElseThrow().bible()).doesNotContain("'흠'으로");
        mvc.perform(get(API + "/1/content/source"))
                .andExpect(jsonPath("$.labEditedAt").doesNotExist());
    }

    @Test
    void seedSkipsExistingContentAndReseedFindsTheCharacterByName() {
        CharacterContent git = CharacterContentSeeder.load("chaerin", 1);
        Optional<Long> reseeded;
        try {
            repository.replace(withBible(git, git.bible() + "\n- 실험실에서 고침"), Instant.now()); // 실험실에서 고친 DB 값
            assertThat(seeder.seed("chaerin", false)).isEmpty(); // 이미 있으면 건너뜀
            assertThat(repository.find(1).orElseThrow().bible()).endsWith("실험실에서 고침");
        } finally {
            reseeded = seeder.seed("chaerin", true); // 이름(채린)으로 캐릭터 1을 찾아 git 값으로 되돌림 (다른 테스트를 위해 항상)
            contents.evict(1);
        }
        assertThat(reseeded).contains(1L);
        assertThat(repository.find(1).orElseThrow().bible()).isEqualTo(git.bible());
        // 로어북 카드도 DB를 거쳐 그대로 (jsonb)
        assertThat(git.lore()).isNotEmpty();
        assertThat(repository.find(1).orElseThrow().lore()).isEqualTo(git.lore());
    }

    @Test
    void higherFileVersionReplacesTheDatabaseAtStartup() {
        CharacterContent git = CharacterContentSeeder.load("chaerin", 1);
        assertThat(git.version()).isPositive();
        try {
            // 공용 DB처럼 옛 버전이 파일 값 그대로 들어가 있으면 → 파일 버전이 높으니 파일로 다시 불러옴
            repository.replace(withBible(git, git.bible() + "\n- 옛 버전").withVersion(git.version() - 1), null);
            assertThat(seeder.seed("chaerin", false)).contains(1L);
            CharacterContent upgraded = repository.find(1).orElseThrow();
            assertThat(upgraded.bible()).isEqualTo(git.bible());
            assertThat(upgraded.version()).isEqualTo(git.version());

            // 같은 버전이면 그대로 둔다 (실험실에서 고친 값 유지)
            repository.replace(withBible(git, git.bible() + "\n- 같은 버전"), null);
            assertThat(seeder.seed("chaerin", false)).isEmpty();
            assertThat(repository.find(1).orElseThrow().bible()).endsWith("같은 버전");

            // 실험실에서 고친 옛 버전은 파일 버전이 높아도 덮지 않는다 (실험실 [파일 값으로 바꾸기]로만)
            repository.replace(
                    withBible(git, git.bible() + "\n- 실험실 옛 버전").withVersion(git.version() - 1), Instant.now());
            assertThat(seeder.seed("chaerin", false)).isEmpty();
            assertThat(repository.find(1).orElseThrow().bible()).endsWith("실험실 옛 버전");
            assertThat(seeder.fileVersion("chaerin")).contains(git.version());
            assertThat(seeder.fileVersion("nope")).isEmpty();
        } finally {
            seeder.seed("chaerin", true); // 다른 테스트를 위해 git 값으로 되돌림
            contents.evict(1);
        }
    }

    private static CharacterContent withBible(CharacterContent c, String bible) {
        return new CharacterContent(
                c.characterId(),
                c.code(),
                c.version(),
                c.speaker(),
                bible,
                c.rules(),
                c.safety(),
                c.expressions(),
                c.expressionGuide(),
                c.stageTones(),
                c.lines(),
                c.scores(),
                c.habits(),
                c.lore(),
                c.episodes(),
                c.voice());
    }
}
