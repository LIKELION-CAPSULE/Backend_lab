package com.capsule.dialogue;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.in;
import static org.hamcrest.Matchers.nullValue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.asyncDispatch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.capsule.TestcontainersConfiguration;
import com.capsule.content.api.BackgroundQuery;
import com.capsule.content.api.CharacterQuery;
import com.capsule.content.api.ContentTypes.BackgroundInfo;
import com.capsule.content.api.ContentTypes.CharacterInfo;
import com.capsule.content.api.ContentTypes.ExpressionRef;
import com.capsule.content.api.ContentTypes.MotionRef;
import com.capsule.content.api.ContentTypes.Reaction;
import com.capsule.content.api.ReactionQuery;
import com.capsule.dialogue.client.Decider;
import com.capsule.dialogue.client.LlmGateway;
import com.capsule.dialogue.config.CharacterContentSeeder;
import com.capsule.dialogue.config.DialogueProperties;
import com.capsule.dialogue.dto.CharacterContent;
import com.capsule.dialogue.dto.CharacterContent.Episode;
import com.capsule.dialogue.dto.EpisodesResponse;
import com.capsule.dialogue.dto.LlmPurpose;
import com.capsule.dialogue.service.BackgroundPicker;
import com.capsule.dialogue.service.CharacterContents;
import com.capsule.dialogue.service.ChatReplier;
import com.capsule.relation.api.RelationCommands;
import com.capsule.relation.api.RelationQuery;
import com.capsule.relation.api.RelationTypes.AffinityChange;
import com.capsule.relation.api.RelationTypes.ChatScore;
import com.capsule.relation.api.RelationTypes.RelationView;
import com.capsule.relation.api.RelationTypes.SignalType;
import com.capsule.session.api.ConnectionMessageCounter;
import com.capsule.session.api.ConnectionOpeningHandler;
import com.capsule.session.api.SessionClosingHandler;
import com.capsule.session.api.SessionQuery;
import com.capsule.session.api.SessionTypes.SessionClosing;
import com.capsule.session.api.SessionTypes.SessionEventInfo;
import com.capsule.session.api.SessionTypes.SessionInfo;
import com.capsule.user.api.MemoryQuery;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;

/**
 * 이벤트 반응(19)·메시지(20)·종료 마무리. 다른 모듈 api는 전부 목, LLM은 Fake 공급자를 쓰는 게이트웨이의 스파이.
 * RETURN만 LLM 반응으로 켜서 고정 대사와 LLM 대사 두 길을 다 본다.
 */
@SpringBootTest(properties = "capsule.dialogue.reaction-llm-triggers=RETURN")
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
class DialogueTest {

    private static final long CHARACTER_ID = 1; // 시드 채린

    @MockitoBean
    SessionQuery sessionQuery;

    @MockitoBean // 답장 저장 때 진행 중이면 대화 수 +1 (6단계). 기본은 진행 중
    ConnectionMessageCounter messageCounter;

    @MockitoBean
    CharacterQuery characterQuery;

    @MockitoBean // 캐릭터 설정(말포이)을 불러오지 않는다: 이 테스트는 설정 없는 캐릭터(공통 고정 대사 · SIMPLE) 기준
    CharacterContentSeeder seeder;

    @MockitoBean
    ReactionQuery reactionQuery;

    @MockitoBean
    RelationQuery relationQuery;

    @MockitoBean
    RelationCommands relationCommands;

    @MockitoBean
    MemoryQuery memoryQuery;

    @MockitoBean // 시드 메이트에 배경 데이터를 넣지 않으려고 (실제 조회는 content BackgroundQueryTest)
    BackgroundQuery backgroundQuery;

    @MockitoSpyBean
    LlmGateway llm;

    @MockitoSpyBean
    Decider decider;

    @MockitoSpyBean
    CharacterContents characterContents;

    @Autowired
    MockMvc mvc;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    SessionClosingHandler closingHandler;

    @Autowired
    ConnectionOpeningHandler openingHandler;

    @Autowired
    com.capsule.dialogue.service.EpisodeService episodeService;

    @Autowired
    DialogueProperties props;

    long userId;
    long sessionId;

    @BeforeEach
    void setUp() {
        userId = jdbc.queryForObject(
                "INSERT INTO users (nickname, email, password) VALUES ('테스트', ?, 'x') RETURNING id",
                Long.class,
                UUID.randomUUID() + "@dialogue.test");
        sessionId = jdbc.queryForObject(
                "INSERT INTO connections (user_id, character_id) VALUES (?, 1) RETURNING id", Long.class, userId);
        when(sessionQuery.find(sessionId))
                .thenReturn(Optional.of(new SessionInfo(sessionId, userId, 1, CHARACTER_ID, Instant.now(), null)));
        when(messageCounter.countReply(sessionId)).thenReturn(true);
        when(characterQuery.find(CHARACTER_ID))
                .thenReturn(Optional.of(
                        new CharacterInfo(CHARACTER_ID, 1, "채린", null, List.of("츤데레"), "짝꿍", true, null, null)));
        when(reactionQuery.pick(anyLong(), anyString(), any())).thenReturn(Reaction.NONE);
        when(backgroundQuery.current(anyLong(), any())).thenCallRealMethod();
        when(relationQuery.view(userId, CHARACTER_ID)).thenReturn(view(1, 80));
    }

    /** 관계 단계(stage)와 호감도만 의미 있는 조회 결과 */
    private static RelationView view(int stage, int points) {
        return new RelationView(CHARACTER_ID, 1, "단계" + stage, points, 0, null, stage, "단계" + stage, 0, 3600);
    }

    private static AffinityChange change(int delta, int points) {
        return new AffinityChange(delta, points, 1, false, 1, "단계1");
    }

    // --- 19 이벤트 반응 ---

    @Test
    void idleTalkGetsAnIdleLineAndMotionFollowsEmotion() throws Exception {
        // 말 걸기 (18 IDLE_TALK → 19 IDLE, J-20): 이 테스트는 LLM 반응을 RETURN만 켜서 미리 쓴 IDLE 대사가 나온다
        event(10, "IDLE_TALK", false, false);
        when(reactionQuery.pick(CHARACTER_ID, "HAPPY", null))
                .thenReturn(new Reaction(
                        new MotionRef("TapBody", "motions/wave.motion3.json"),
                        new ExpressionRef("웃음", "exp/smile.exp3.json")));
        UUID requestId = UUID.randomUUID();

        react(10, "{\"requestId\":\"" + requestId + "\",\"tts\":true}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.requestId").value(requestId.toString()))
                .andExpect(jsonPath("$.data.trigger").doesNotExist())
                .andExpect(jsonPath("$.data.characters.length()").value(1))
                .andExpect(jsonPath("$.data.characters[0].characterId").value(CHARACTER_ID))
                .andExpect(jsonPath("$.data.characters[0].content")
                        .value(in(List.of("조용하네. 뭐 하고 있어?", "나 심심해. 얘기 좀 하자."))))
                .andExpect(jsonPath("$.data.characters[0].emotion").value("HAPPY"))
                .andExpect(jsonPath("$.data.characters[0].motion.group").value("TapBody"))
                .andExpect(jsonPath("$.data.characters[0].expression.file").value("exp/smile.exp3.json"))
                .andExpect(jsonPath("$.data.characters[0].affinity").doesNotExist())
                .andExpect(jsonPath("$.data.characters[0].fallback").value(false))
                // tts: true → 대사 음성 (2026-11-25 19 '음성', 가짜 공급자는 무음 mp3) + 보이스 20
                .andExpect(jsonPath("$.data.characters[0].audioBase64").isNotEmpty())
                .andExpect(jsonPath("$.data.charged").value(20));
        verify(reactionQuery).pick(CHARACTER_ID, "HAPPY", null); // 명세 19: trigger가 아니라 감정으로 고름
        verifyNoInteractions(relationCommands); // 호감도는 18이 맡는다 (여기선 단계만 읽음)
    }

    @Test
    void awayIntensityGoesToLineNotMotion() throws Exception {
        event(11, "AWAY", false, false);

        react(11, "{\"requestId\":\"" + UUID.randomUUID() + "\",\"intensity\":2}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.characters[0].content").value(in(List.of("아직이야? 기다리고 있을게.", "언제 와?"))))
                .andExpect(jsonPath("$.data.characters[0].emotion").value("SAD"))
                .andExpect(jsonPath("$.data.characters[0].motion").value(nullValue()));
        verify(reactionQuery).pick(CHARACTER_ID, "SAD", null);
    }

    @Test
    void awayIntensityOutOfRangeIsRejected() throws Exception {
        event(16, "AWAY", false, false);
        for (int intensity : new int[] {0, 4}) {
            react(16, "{\"requestId\":\"" + UUID.randomUUID() + "\",\"intensity\":" + intensity + "}")
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
        }
    }

    @Test
    void motionEventsGetTheirOwnLines() throws Exception {
        String[][] cases = {
            {"DROWSY", "졸려? 기지개 한 번 켜.", "눈이 감기는 것 같은데… 괜찮아?", "NEUTRAL"},
            {"YAWN", "하품했지? 물 한 모금 마시고 와.", "피곤하구나. 스트레칭 한 번 하자.", "NEUTRAL"},
            {"WAVE", "나도 안녕!", "응, 나 여기 있어.", "HAPPY"},
            {"HEAD_TURN", "어디 봐?", "뭐 있어?", "NEUTRAL"}
        };
        long eventId = 20;
        for (String[] c : cases) {
            event(eventId, c[0], false, false);
            react(eventId++, "{\"requestId\":\"" + UUID.randomUUID() + "\"}")
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.characters[0].content").value(in(List.of(c[1], c[2]))))
                    .andExpect(jsonPath("$.data.characters[0].emotion").value(c[3]))
                    .andExpect(jsonPath("$.data.characters[0].fallback").value(false));
        }
    }

    @Test
    void fixedLineFollowsRelationLevel() throws Exception {
        event(15, "AWAY", false, false);
        when(relationQuery.stage(userId, CHARACTER_ID)).thenReturn(3); // 말투 단계는 친밀도 (ADR 0039)

        // Lv.3: AWAY의 3 이상 칸. 강도 2도 AWAY_2의 3 이상 칸
        react(15, "{\"requestId\":\"" + UUID.randomUUID() + "\"}")
                .andExpect(jsonPath("$.data.characters[0].content")
                        .value(in(List.of("또 도망가는 거야~?", "빨리 와. 혼자 있으면 심심하단 말이야."))));
        react(15, "{\"requestId\":\"" + UUID.randomUUID() + "\",\"intensity\":2}")
                .andExpect(jsonPath("$.data.characters[0].content")
                        .value(in(List.of("1분이나 지났어. 나 삐질 거야?", "어디서 뭐 해~ 빨리 와."))));
    }

    @Test
    void intensityIsIgnoredExceptForAway() throws Exception {
        event(12, "IDLE_TALK", false, false);

        react(12, "{\"requestId\":\"" + UUID.randomUUID() + "\",\"intensity\":3}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.characters[0].content")
                        .value(in(List.of("조용하네. 뭐 하고 있어?", "나 심심해. 얘기 좀 하자."))));
        verify(reactionQuery).pick(CHARACTER_ID, "HAPPY", null);
    }

    @Test
    void llmReactionIsGeneratedAndLogged() throws Exception {
        event(14, "RETURN", false, false);

        react(14, "{\"requestId\":\"" + UUID.randomUUID() + "\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.characters[0].content").value(org.hamcrest.Matchers.startsWith("(가짜 반응)")))
                .andExpect(jsonPath("$.data.characters[0].emotion").value("NEUTRAL"))
                .andExpect(jsonPath("$.data.characters[0].fallback").value(false));
        assertThat(jdbc.queryForObject(
                        "SELECT count(*) FROM llm_usages WHERE connection_id = ? AND purpose = 'REACTION'"
                                + " AND source = 'APP' AND status = 'OK' AND cardinality(prompt_version_ids) = 2",
                        Integer.class,
                        sessionId))
                .isEqualTo(1);
    }

    @Test
    void slowLlmReactionFallsBackToFixedLineWithoutEmotion() throws Exception {
        event(13, "RETURN", false, false);
        doAnswer(invocation -> {
                    Thread.sleep(8_000); // llm-budget(7초)보다 길게
                    return invocation.callRealMethod();
                })
                .when(llm)
                .complete(any(), any(), any(), any(), any());

        react(13, "{\"requestId\":\"" + UUID.randomUUID() + "\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.characters[0].content").value(in(List.of("왔네.", "돌아왔구나."))))
                .andExpect(jsonPath("$.data.characters[0].emotion").value(nullValue()))
                .andExpect(jsonPath("$.data.characters[0].motion").value(nullValue()))
                .andExpect(jsonPath("$.data.characters[0].fallback").value(true));
        verify(reactionQuery, never()).pick(anyLong(), anyString(), any()); // 감정이 없으면 동작 없음
    }

    @Test
    void reactionErrors() throws Exception {
        String body = "{\"requestId\":\"" + UUID.randomUUID() + "\"}";
        react(99, body)
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("EVENT_NOT_FOUND"));
        react(99, "{\"requestId\":\"nope\"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_REQUEST"));

        when(sessionQuery.find(sessionId))
                .thenReturn(Optional.of(new SessionInfo(sessionId, userId + 1, 1, CHARACTER_ID, Instant.now(), null)));
        react(99, body)
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("CONNECTION_NOT_FOUND"));

        when(sessionQuery.find(sessionId))
                .thenReturn(
                        Optional.of(new SessionInfo(sessionId, userId, 1, CHARACTER_ID, Instant.now(), Instant.now())));
        react(99, body)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CONNECTION_ENDED"));
    }

    // --- 20 메시지 ---

    @Test
    void sendMessage() throws Exception {
        UUID requestId = UUID.randomUUID();
        when(relationCommands.applyChatScore(eq(userId), eq(CHARACTER_ID), eq(sessionId), eq(requestId), any()))
                .thenReturn(change(1, 81));

        send(requestId, "이거 너무 어려워")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.requestId").value(requestId.toString()))
                .andExpect(jsonPath("$.data.characterId").value(CHARACTER_ID))
                .andExpect(jsonPath("$.data.content").value("「이거 너무 어려워」… 그렇구나. 나도 그래."))
                .andExpect(jsonPath("$.data.emotion").value("NEUTRAL"))
                .andExpect(jsonPath("$.data.motion").value(nullValue()))
                .andExpect(jsonPath("$.data.expression").value(nullValue()))
                .andExpect(jsonPath("$.data.affinity.delta").value(1))
                .andExpect(jsonPath("$.data.affinity.points").value(81))
                .andExpect(jsonPath("$.data.fallback").value(false))
                .andExpect(jsonPath("$.data.audioBase64").value(nullValue()));
        assertThat(rows(requestId)).isEqualTo(2);
        // 호출 기록: 서비스 호출은 원문을 남기지 않는다(log-content=false), 쓴 프롬프트 버전은 남긴다
        assertThat(jdbc.queryForObject(
                        "SELECT count(*) FROM llm_usages WHERE connection_id = ? AND purpose = 'CHAT' AND provider = 'fake'"
                                + " AND request IS NULL AND cardinality(prompt_version_ids) = 2",
                        Integer.class,
                        sessionId))
                .isEqualTo(1);
    }

    @Test
    void replyCanChangeTheBackground() throws Exception {
        // 배경 (명세 20 '배경', ADR 0032): 결정 모델이 고른 배경을 연결에 저장하고 응답으로 알린다.
        // 에피소드 배경이 없는 메이트의 규칙이라 채린 설정에서 에피소드 배경을 걷어 낸다 (있으면 고르지 않음, ADR 0041).
        // 테스트 DB의 설정은 다른 테스트(실험실 reseed 등)가 바꿀 수 있어 파일에서 바로 읽는다
        CharacterContent real = CharacterContentSeeder.load("chaerin", CHARACTER_ID);
        doReturn(Optional.of(real.withEpisodes(real.episodes().stream()
                        .map(e -> new Episode(
                                e.code(),
                                e.title(),
                                e.prompt(),
                                e.unlockStage(),
                                e.samples(),
                                e.tone(),
                                e.lore(),
                                e.talks(),
                                e.dialogues(),
                                null,
                                e.outfit(),
                                e.place(),
                                e.summary(),
                                e.sampleLine()))
                        .toList())))
                .when(characterContents)
                .find(CHARACTER_ID);
        when(backgroundQuery.backgrounds(CHARACTER_ID))
                .thenReturn(List.of(
                        new BackgroundInfo("classroom", "교실", "https://cdn.test/bg/classroom.png", "공부할 때", true),
                        new BackgroundInfo("cafe", "카페", "https://cdn.test/bg/cafe.png", "같이 카페에 갔을 때", false)));
        doAnswer(inv -> {
                    Map<?, ?> questions = inv.getArgument(1);
                    if (!questions.containsKey(BackgroundPicker.QUESTION)) return inv.callRealMethod();
                    return Map.of(BackgroundPicker.QUESTION, new Decider.Decision("cafe", 0.9));
                })
                .when(decider)
                .decide(anyString(), any(), any());
        when(relationCommands.applyChatScore(eq(userId), eq(CHARACTER_ID), eq(sessionId), any(), any()))
                .thenReturn(change(0, 80));

        UUID requestId = UUID.randomUUID();
        send(requestId, "카페 가서 하자")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.background.code").value("cafe"))
                .andExpect(jsonPath("$.data.background.name").value("카페"))
                .andExpect(jsonPath("$.data.background.imageUrl").value("https://cdn.test/bg/cafe.png"));
        assertThat(jdbc.queryForObject("SELECT background_code FROM connections WHERE id = ?", String.class, sessionId))
                .isEqualTo("cafe");
        // 재전송은 감정 · 표정처럼 배경도 다시 주지 않는다
        send(requestId, "카페 가서 하자").andExpect(jsonPath("$.data.background").value(nullValue()));
    }

    @Test
    void episodeBackgroundStaysForTheWholeConnection() throws Exception {
        // 채린은 에피소드마다 배경이 붙어 있다: 배경이 여러 장이어도 답장으로 바꾸지 않는다 (ADR 0041)
        doReturn(Optional.of(CharacterContentSeeder.load("chaerin", CHARACTER_ID)))
                .when(characterContents)
                .find(CHARACTER_ID);
        when(backgroundQuery.backgrounds(CHARACTER_ID))
                .thenReturn(List.of(
                        new BackgroundInfo("classroom_sunset", "노을 교실", "https://cdn.test/bg/ep01.webp", null, true),
                        new BackgroundInfo("cafe_afternoon", "카페", "https://cdn.test/bg/ep03.webp", null, false)));
        UUID requestId = UUID.randomUUID();
        when(relationCommands.applyChatScore(eq(userId), eq(CHARACTER_ID), eq(sessionId), eq(requestId), any()))
                .thenReturn(change(0, 80));
        send(requestId, "카페 가자").andExpect(jsonPath("$.data.background").value(nullValue()));
        verify(decider, never()).decide(anyString(), argThat(q -> q.containsKey(BackgroundPicker.QUESTION)), any());
    }

    @Test
    void connectionStartFixesTheSceneAndGivesItsBackground() {
        // 16 연결 시작이 부르는 자리 (ADR 0041): 장면을 이 연결에 고정하고 그 장면의 배경 · 의상. 친밀도 1이면 EP01
        doReturn(Optional.of(CharacterContentSeeder.load("chaerin", CHARACTER_ID)))
                .when(characterContents)
                .find(CHARACTER_ID);
        when(relationQuery.stage(userId, CHARACTER_ID)).thenReturn(1);

        assertThat(openingHandler.open(sessionId, userId, CHARACTER_ID))
                .isEqualTo(new ConnectionOpeningHandler.Opening("EP01", "classroom_sunset", "school_uniform"));
        assertThat(jdbc.queryForObject(
                        "SELECT episode_code FROM mate_connection_episodes WHERE connection_id = ?",
                        String.class,
                        sessionId))
                .isEqualTo("EP01");
        // 연결 중에 친밀도가 올라도 이어하기(17)에서 다시 부르면 같은 장면 (다음 연결부터 바뀜)
        when(relationQuery.stage(userId, CHARACTER_ID)).thenReturn(5);
        assertThat(openingHandler.open(sessionId, userId, CHARACTER_ID).episode())
                .isEqualTo("EP01");
        // 50 에피소드 목록: 장면마다 등록된 배경 · 의상만 (등록 전이면 null)
        when(backgroundQuery.backgrounds(CHARACTER_ID))
                .thenReturn(List.of(
                        new BackgroundInfo("classroom_sunset", "노을 교실", "https://cdn.test/bg/ep01.webp", null, true)));
        java.time.Instant met = java.time.Instant.parse("2026-11-20T10:00:00Z");
        when(relationQuery.stageReachedAt(userId, CHARACTER_ID)).thenReturn(java.util.Map.of(1, met));
        EpisodesResponse list = episodeService.list(userId, CHARACTER_ID);
        // 화면 문구 (장소 · 한 줄 소개 · 대사 예시)와 열린 때: 단계 시각을 모르는 장면은 null
        assertThat(list.episodes().getFirst().place()).isEqualTo("교실");
        assertThat(list.episodes().getFirst().sampleLine()).startsWith("창밖 좀 봐.");
        assertThat(list.episodes().getFirst().unlockedAt()).isEqualTo(met);
        assertThat(list.episodes().get(1).unlockedAt()).isNull();
        assertThat(list.episodes().getFirst().background())
                .isEqualTo(new EpisodesResponse.Look("classroom_sunset", "노을 교실", "https://cdn.test/bg/ep01.webp"));
        assertThat(list.episodes().get(1).background()).isNull(); // study_room_night 미등록
        assertThat(list.episodes().getFirst().outfit()).isNull(); // 의상 미등록
        // 에피소드 설정이 없는 캐릭터면 모두 null (메이트 기본 배경 · 모델)
        doReturn(Optional.empty()).when(characterContents).find(CHARACTER_ID);
        assertThat(openingHandler.open(sessionId, userId, CHARACTER_ID))
                .isEqualTo(ConnectionOpeningHandler.Opening.NONE);
    }

    @Test
    void mateWithoutBackgroundsNeverAsksAboutThem() throws Exception {
        UUID requestId = UUID.randomUUID();
        when(relationCommands.applyChatScore(eq(userId), eq(CHARACTER_ID), eq(sessionId), eq(requestId), any()))
                .thenReturn(change(0, 80));
        send(requestId, "안녕").andExpect(jsonPath("$.data.background").value(nullValue()));
        verify(decider, never()).decide(anyString(), argThat(q -> q.containsKey(BackgroundPicker.QUESTION)), any());
    }

    // --- 28 메시지 스트리밍 ---

    @Test
    void streamMessageSendsReplyThenDone() throws Exception {
        UUID requestId = UUID.randomUUID();
        when(relationCommands.applyChatScore(eq(userId), eq(CHARACTER_ID), eq(sessionId), eq(requestId), any()))
                .thenReturn(change(1, 81));

        String body = streamed(requestId, "이거 너무 어려워", MediaType.TEXT_EVENT_STREAM);
        // 대사가 먼저 reply로, 끝에 20번 응답 전체가 done으로 (Fake 공급자는 원문을 한 번에 넘긴다)
        assertThat(body).contains("event:reply\ndata:{\"content\":\"「이거 너무 어려워」… 그렇구나. 나도 그래.\",\"narration\":null}");
        assertThat(body.indexOf("event:reply")).isLessThan(body.indexOf("event:done"));
        assertThat(body)
                .contains("event:done\ndata:{\"requestId\":\"" + requestId + "\"")
                .contains("\"affinity\":{\"delta\":1")
                .contains("\"fallback\":false")
                .doesNotContain("event:error");
        assertThat(rows(requestId)).isEqualTo(2);

        // 재전송은 저장된 답장을 done 한 번으로 (20과 같은 규칙: 감정 null)
        String again = streamed(requestId, "이거 너무 어려워", MediaType.TEXT_EVENT_STREAM);
        assertThat(again).doesNotContain("event:reply").contains("event:done").contains("\"emotion\":null");
        assertThat(rows(requestId)).isEqualTo(2);
    }

    @Test
    void streamWorksBehindAProxyThatOnlyAcceptsJson() throws Exception {
        // 프론트 프록시는 지금 accept: application/json을 붙인다. 그래도 스트림이 와야 프록시를 안 고쳐도 된다
        String body = streamed(UUID.randomUUID(), "안녕", MediaType.APPLICATION_JSON);
        assertThat(body).contains("event:reply").contains("event:done");
    }

    @Test
    void streamErrorsBeforeOpeningAreJson() throws Exception {
        mvc.perform(post("/api/connections/{sessionId}/messages/stream", sessionId)
                        .with(jwt().jwt(j -> j.subject(String.valueOf(userId))))
                        // 명세 28: Accept는 둘 다 (event-stream만 보내면 에러 JSON을 쓸 수 없어 실패한다)
                        .accept(MediaType.TEXT_EVENT_STREAM, MediaType.APPLICATION_JSON)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"requestId\":\"" + UUID.randomUUID() + "\",\"characterId\":999,\"content\":\"안녕\","
                                + "\"inputType\":\"TEXT\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("CHARACTER_NOT_IN_SESSION"));
    }

    @Test
    void streamWithoutAFirstWordInTimeFallsBack() throws Exception {
        doAnswer(invocation -> {
                    Thread.sleep(8_000); // llm-budget(7초)보다 길게
                    return invocation.callRealMethod();
                })
                .when(llm)
                .complete(any(), any(), any(), any(), any());
        UUID requestId = UUID.randomUUID();
        when(relationCommands.applyChatScore(userId, CHARACTER_ID, sessionId, requestId, ChatScore.none()))
                .thenReturn(change(0, 80));

        String body = streamed(requestId, "이거 어려워", MediaType.TEXT_EVENT_STREAM);
        // 첫 대사가 마감(7초) 안에 안 왔으니 reply 없이 대체 대사 done 한 번 (늦게 온 글은 보내지 않는다)
        assertThat(body).doesNotContain("event:reply");
        assertThat(body).contains("\"content\":\"미안, 잠깐 딴생각했어. 다시 말해줄래?\"").contains("\"fallback\":true");
        verify(relationCommands).applyChatScore(userId, CHARACTER_ID, sessionId, requestId, ChatScore.none());
    }

    @Test
    void streamKeepsWaitingOnceTheFirstWordIsOut() throws Exception {
        // 첫 대사는 바로 나왔는데 끝나는 데 8초(마감 7초를 넘김): 이미 보인 글을 대체 대사로 바꾸지 않고 끝까지 기다린다
        doAnswer(invocation -> {
                    java.util.function.Consumer<String> onText = invocation.getArgument(4);
                    if (invocation.getArgument(0) != LlmPurpose.CHAT || onText == null)
                        return invocation.callRealMethod();
                    onText.accept("{\"reply\":\"잠깐만");
                    Object result = invocation.callRealMethod(); // 게이트웨이는 시작할 때만 마감을 본다
                    Thread.sleep(8_000); // 스트림이 늦게 끝남
                    return result;
                })
                .when(llm)
                .complete(any(), any(), any(), any(), any());
        UUID requestId = UUID.randomUUID();
        when(relationCommands.applyChatScore(eq(userId), eq(CHARACTER_ID), eq(sessionId), eq(requestId), any()))
                .thenReturn(change(0, 80));

        String body = streamed(requestId, "이거 어려워", MediaType.TEXT_EVENT_STREAM);
        assertThat(body).contains("event:reply\ndata:{\"content\":\"잠깐만\",\"narration\":null}");
        assertThat(body).contains("\"content\":\"「이거 어려워」… 그렇구나. 나도 그래.\"").contains("\"fallback\":false");
    }

    /** 28을 불러 스트림이 끝날 때까지 받은 본문 */
    private String streamed(UUID requestId, String content, MediaType accept) throws Exception {
        MvcResult started = mvc.perform(post("/api/connections/{sessionId}/messages/stream", sessionId)
                        .with(jwt().jwt(j -> j.subject(String.valueOf(userId))))
                        .accept(accept)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"requestId\":\"" + requestId + "\",\"characterId\":" + CHARACTER_ID
                                + ",\"content\":\"" + content + "\",\"inputType\":\"TEXT\"}"))
                .andExpect(request().asyncStarted())
                .andReturn();
        mvc.perform(asyncDispatch(started)).andExpect(status().isOk());
        return started.getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
    }

    /** 이 말을 보내고 relation에 넘긴 점수 */
    private ChatScore scoreOf(String content) throws Exception {
        UUID id = UUID.randomUUID();
        send(id, content).andExpect(status().isOk());
        org.mockito.ArgumentCaptor<ChatScore> score = org.mockito.ArgumentCaptor.forClass(ChatScore.class);
        verify(relationCommands).applyChatScore(eq(userId), eq(CHARACTER_ID), eq(sessionId), eq(id), score.capture());
        return score.getValue();
    }

    /** 말의 종류 질문에는 말마다 정한 답을, 다른 질문(기억 등)은 Fake 그대로. 없는 말은 NEUTRAL */
    private void deciderReads(Map<String, Decider.Decision> byMessage) {
        doAnswer(inv -> {
                    Map<?, ?> questions = inv.getArgument(1);
                    if (!questions.containsKey(ChatReplier.QUESTION)) return inv.callRealMethod();
                    String state = inv.getArgument(0);
                    return Map.of(
                            ChatReplier.QUESTION,
                            byMessage.entrySet().stream()
                                    .filter(e -> state.endsWith("사용자의 마지막 말: " + e.getKey()))
                                    .map(Map.Entry::getValue)
                                    .findFirst()
                                    .orElse(new Decider.Decision("NEUTRAL", 0.9)));
                })
                .when(decider)
                .decide(anyString(), any(), any());
    }

    @Test
    void chatIsScoredByTheDeciderAndSessionRules() throws Exception {
        // 결정 모델이 문장 뜻으로 종류, 점수표(application.yml chat-scores)로 점수 (명세 20, 말 패턴 폐기)
        Map<String, Decider.Decision> picks = new java.util.HashMap<>();
        for (String s : List.of("고마워 진짜", "고맙다 정말", "감사합니다요")) picks.put(s, new Decider.Decision("THANKS", 0.9));
        for (String s : List.of("요즘 너무 힘들어", "진짜 불안해 죽겠어")) picks.put(s, new Decider.Decision("CONFIDE", 0.9));
        for (String s : List.of("아 꺼져 좀", "닥쳐 진짜")) picks.put(s, new Decider.Decision("RUDE", 0.9));
        for (String s : List.of("ㅇㅇ", "ㄴㄴ")) picks.put(s, new Decider.Decision("LOW_EFFORT", 0.9));
        picks.put("너 하나도 안 귀엽거든", new Decider.Decision("COMPLIMENT", 0.4)); // 확신이 낮으면 0점
        deciderReads(picks);

        assertThat(scoreOf("오늘 날씨 좋다")).isEqualTo(new ChatScore(SignalType.NEUTRAL, 0, 0));
        assertThat(scoreOf("너 하나도 안 귀엽거든")).isEqualTo(new ChatScore(SignalType.NEUTRAL, 0, 0));
        assertThat(scoreOf("고마워 진짜")).isEqualTo(new ChatScore(SignalType.THANKS, 2, 0));
        assertThat(scoreOf("고맙다 정말")).isEqualTo(new ChatScore(SignalType.THANKS, 2, 0));
        assertThat(scoreOf("감사합니다요")).isEqualTo(new ChatScore(SignalType.THANKS, 0, 0)); // 10턴 안 세 번째
        assertThat(scoreOf("요즘 너무 힘들어")).isEqualTo(new ChatScore(SignalType.CONFIDE, 3, 0));
        assertThat(scoreOf("진짜 불안해 죽겠어")).isEqualTo(new ChatScore(SignalType.CONFIDE, 0, 0)); // 세션당 1번
        assertThat(scoreOf("아 꺼져 좀")).isEqualTo(new ChatScore(SignalType.RUDE, -4, 0));
        assertThat(scoreOf("닥쳐 진짜")).isEqualTo(new ChatScore(SignalType.RUDE, -6, 0)); // 같은 세션 반복
        assertThat(scoreOf("ㅇㅇ")).isEqualTo(new ChatScore(SignalType.LOW_EFFORT, 0, 0));
        assertThat(scoreOf("ㄴㄴ")).isEqualTo(new ChatScore(SignalType.LOW_EFFORT, -1, 0)); // 같은 세션 반복
        assertThat(jdbc.queryForObject(
                        "SELECT signal FROM chat_messages WHERE connection_id = ? AND sender = 'USER' ORDER BY id LIMIT 1",
                        String.class,
                        sessionId))
                .isEqualTo("NEUTRAL");
    }

    @Test
    void severeWordsNeedHighConfidence() throws Exception {
        deciderReads(Map.of(
                "섹스 얘기 하자", new Decider.Decision("HATE_OR_SEXUAL", 0.9),
                "야동 같은 소리", new Decider.Decision("HATE_OR_SEXUAL", 0.7)));
        assertThat(scoreOf("섹스 얘기 하자")).isEqualTo(new ChatScore(SignalType.HATE_OR_SEXUAL, -10, 30));
        // 0.6 이상이지만 0.8보다 낮으면 RUDE로 (비율 감점 오탐 방지)
        assertThat(scoreOf("야동 같은 소리")).isEqualTo(new ChatScore(SignalType.RUDE, -4, 0));

        // 결정 호출이 실패해도 답장은 나가고 0점 (NEUTRAL)
        doThrow(new IllegalStateException("결정 실패")).when(decider).decide(anyString(), any(), any());
        UUID failed = UUID.randomUUID();
        send(failed, "섹드립 ㄱ")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.fallback").value(false));
        verify(relationCommands)
                .applyChatScore(userId, CHARACTER_ID, sessionId, failed, new ChatScore(SignalType.NEUTRAL, 0, 0));
    }

    @Test
    void factsAreKeptUpdatedAndCappedAt20() throws Exception {
        // 결정 모델이 '새로 저장'을 고르면 LLM이 한 줄로 쓴다
        doAnswer(inv -> {
                    Map<?, ?> questions = inv.getArgument(1);
                    return questions.containsKey("memory")
                            ? Map.of("memory", new Decider.Decision("ADD", 0.9))
                            : inv.callRealMethod();
                })
                .when(decider)
                .decide(anyString(), any(), any());
        send(UUID.randomUUID(), "나 이번 달에 토익 800 목표야").andExpect(status().isOk());
        assertThat(jdbc.queryForList("SELECT content FROM character_memories WHERE user_id = ?", String.class, userId))
                .singleElement()
                .asString()
                .startsWith("(가짜 기억)");

        // 20개가 차 있으면 하나 버리고 넣는다 (Fake는 버릴 것으로 첫 보기 = 가장 오래된 것)
        for (int i = 0; i < 19; i++) {
            jdbc.update(
                    "INSERT INTO character_memories (user_id, character_id, content) VALUES (?, ?, ?)",
                    userId,
                    CHARACTER_ID,
                    "사실 " + i);
        }
        send(UUID.randomUUID(), "나 밤에 공부가 잘 돼").andExpect(status().isOk());
        assertThat(jdbc.queryForObject(
                        "SELECT count(*) FROM character_memories WHERE user_id = ?", Integer.class, userId))
                .isEqualTo(20);

        // 전화번호 같은 개인정보는 결정 모델에 묻지도 않는다
        int before = jdbc.queryForObject("SELECT count(*) FROM llm_usages WHERE purpose = 'MEMORY'", Integer.class);
        send(UUID.randomUUID(), "내 번호 010-1234-5678 이야").andExpect(status().isOk());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM llm_usages WHERE purpose = 'MEMORY'", Integer.class))
                .isEqualTo(before);
    }

    @Test
    void replyEmotionPicksMotionAndExpression() throws Exception {
        // Fake 답장의 감정은 NEUTRAL
        when(reactionQuery.pick(CHARACTER_ID, "NEUTRAL", null))
                .thenReturn(new Reaction(
                        new MotionRef("Idle", "motions/nod.motion3.json"),
                        new ExpressionRef("calm", "exp/calm.exp3.json")));

        send(UUID.randomUUID(), "이거 너무 어려워")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.emotion").value("NEUTRAL"))
                .andExpect(jsonPath("$.data.motion.file").value("motions/nod.motion3.json"))
                .andExpect(jsonPath("$.data.expression.name").value("calm"));
    }

    @Test
    void characterMustBeTheSessionCharacter() throws Exception {
        mvc.perform(post("/api/connections/{sessionId}/messages", sessionId)
                        .with(jwt().jwt(j -> j.subject(String.valueOf(userId))))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"requestId\":\"" + UUID.randomUUID()
                                + "\",\"characterId\":2,\"content\":\"안녕\",\"inputType\":\"TEXT\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("CHARACTER_NOT_IN_SESSION"));
        verify(llm, never()).complete(any(), any(), any(), any(), any());
    }

    @Test
    void resendWithSameRequestIdIsHandledOnce() throws Exception {
        UUID requestId = UUID.randomUUID();
        when(relationCommands.applyChatScore(eq(userId), eq(CHARACTER_ID), eq(sessionId), eq(requestId), any()))
                .thenReturn(change(1, 81));
        send(requestId, "졸려").andExpect(status().isOk());

        send(requestId, "졸려")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.content").value("「졸려」… 그렇구나. 나도 그래."))
                .andExpect(jsonPath("$.data.affinity.delta").value(0))
                .andExpect(jsonPath("$.data.affinity.points").value(80));
        verify(llm, times(1)).complete(eq(LlmPurpose.CHAT), any(), any(), any(), any());
        verify(relationCommands, times(1)).applyChatScore(anyLong(), anyLong(), anyLong(), any(), any());
        assertThat(rows(requestId)).isEqualTo(2);
    }

    @Test
    void invalidMessages() throws Exception {
        send(UUID.randomUUID(), "   ")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("EMPTY_MESSAGE"));
        send(UUID.randomUUID(), "가".repeat(301))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
    }

    @Test
    void messageOverTheLimitInAMinuteIsRejected() throws Exception {
        for (int i = 0; i < props.messageLimit(); i++) {
            send(UUID.randomUUID(), "파이팅").andExpect(status().isOk());
        }
        UUID rejected = UUID.randomUUID();
        send(rejected, "파이팅")
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.code").value("TOO_MANY_REQUESTS"));
        assertThat(rows(rejected)).isZero(); // 한도 검사 전에 저장한 사용자 말은 지운다
    }

    @Test
    void resendWhileFirstIsStillRunningIsNotCountedAgainstRateLimit() throws Exception {
        for (int i = 0; i < props.messageLimit() - 1; i++) {
            send(UUID.randomUUID(), "파이팅").andExpect(status().isOk());
        }
        UUID requestId = UUID.randomUUID();
        CountDownLatch replying = new CountDownLatch(1);
        doAnswer(invocation -> {
                    replying.countDown();
                    Thread.sleep(2_000);
                    return invocation.callRealMethod();
                })
                .when(llm)
                .complete(any(), any(), any(), any(), any());

        // 한도의 마지막 요청이 LLM을 기다리는 동안 같은 requestId로 재전송 → 한도에 세지 않고 같은 답장
        CompletableFuture<MvcResult> first = CompletableFuture.supplyAsync(() -> {
            try {
                return send(requestId, "졸려").andReturn();
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        });
        assertThat(replying.await(5, TimeUnit.SECONDS)).isTrue();

        send(requestId, "졸려")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.content").value("「졸려」… 그렇구나. 나도 그래."));
        assertThat(first.get(10, TimeUnit.SECONDS).getResponse().getStatus()).isEqualTo(200);
        assertThat(rows(requestId)).isEqualTo(2);
    }

    @Test
    void slowLlmFallsBackWithoutAffinityChange() throws Exception {
        doAnswer(invocation -> {
                    Thread.sleep(8_000); // llm-budget(7초)보다 길게
                    return invocation.callRealMethod();
                })
                .when(llm)
                .complete(any(), any(), any(), any(), any());
        UUID requestId = UUID.randomUUID();
        when(relationCommands.applyChatScore(userId, CHARACTER_ID, sessionId, requestId, ChatScore.none()))
                .thenReturn(change(0, 80));

        send(requestId, "이거 어려워")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.content").value("미안, 잠깐 딴생각했어. 다시 말해줄래?"))
                .andExpect(jsonPath("$.data.emotion").value(nullValue()))
                .andExpect(jsonPath("$.data.fallback").value(true))
                .andExpect(jsonPath("$.data.affinity.delta").value(0))
                .andExpect(jsonPath("$.data.affinity.points").value(80))
                .andExpect(jsonPath("$.data.background").value(nullValue()));
        // 대체 대사면 배경을 고르지 않는다 (명세 20 '배경')
        verify(backgroundQuery, never()).backgrounds(anyLong());
        // 대체 대사면 0점으로만 부른다 (호감도 변화 없음, relation 잠금 순서만 지킴)
        verify(relationCommands).applyChatScore(userId, CHARACTER_ID, sessionId, requestId, ChatScore.none());
    }

    @Test
    void resendWhileFirstIsStillAnsweringWaitsForThatAnswer() throws Exception {
        UUID requestId = UUID.randomUUID();
        send(UUID.randomUUID(), "대화방 만들기").andExpect(status().isOk());
        long conversationId = jdbc.queryForObject("SELECT id FROM conversations WHERE user_id = ?", Long.class, userId);
        // 먼저 온 요청이 사용자 말을 저장하고 LLM을 기다리는 중인 상태를 만든다. 1초 뒤 그 요청이 답장을 저장한다
        jdbc.update(
                "INSERT INTO chat_messages (conversation_id, connection_id, request_id, sender, content) VALUES (?, ?, ?, 'USER', '처리 중')",
                conversationId,
                sessionId,
                requestId);
        CompletableFuture.runAsync(() -> {
            try {
                Thread.sleep(1_000);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            jdbc.update(
                    "INSERT INTO chat_messages (conversation_id, connection_id, request_id, sender, content) VALUES (?, ?, ?, 'CHARACTER', '먼저 온 요청의 답')",
                    conversationId,
                    sessionId,
                    requestId);
        });

        send(requestId, "처리 중")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.content").value("먼저 온 요청의 답"))
                .andExpect(jsonPath("$.data.affinity.delta").value(0));
        verify(llm, times(1)).complete(eq(LlmPurpose.CHAT), any(), any(), any(), any()); // 대화방 만들기 한 번뿐
    }

    @Test
    void staleQuestionWithoutAnswerIsTakenOverAtOnce() throws Exception {
        UUID requestId = UUID.randomUUID();
        send(UUID.randomUUID(), "대화방 만들기").andExpect(status().isOk());
        long conversationId = jdbc.queryForObject("SELECT id FROM conversations WHERE user_id = ?", Long.class, userId);
        // 1분 전에 저장되고 답이 없는 사용자 말 = 먼저 온 요청이 중간에 죽음
        jdbc.update(
                "INSERT INTO chat_messages (conversation_id, connection_id, request_id, sender, content, created_at)"
                        + " VALUES (?, ?, ?, 'USER', '졸려', now() - interval '1 minute')",
                conversationId,
                sessionId,
                requestId);

        long started = System.nanoTime();
        send(requestId, "졸려")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.content").value("「졸려」… 그렇구나. 나도 그래."));
        assertThat((System.nanoTime() - started) / 1_000_000).isLessThan(3_000); // 8초를 기다리지 않는다
        assertThat(rows(requestId)).isEqualTo(2);
    }

    @Test
    void sessionEndedWhileAnsweringLeavesNothingBehind() throws Exception {
        UUID requestId = UUID.randomUUID();
        // 요청을 받을 때는 진행 중, 답장을 저장하기 직전에는 끝남 (그사이 공부 종료가 커밋됨 → 대화 수를 못 올림)
        when(messageCounter.countReply(sessionId)).thenReturn(false);

        send(requestId, "다 했다")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CONNECTION_ENDED"));
        assertThat(rows(requestId)).isZero(); // 답장도, 답을 못 받은 사용자 말도 남지 않는다
    }

    // --- 22 종료 때 마무리 ---

    @Test
    void closeWritesARecapCardMarksMessagesAndReturnsClosingLine() throws Exception {
        send(UUID.randomUUID(), "파이팅").andExpect(status().isOk());
        long conversationId = jdbc.queryForObject("SELECT id FROM conversations WHERE user_id = ?", Long.class, userId);
        // 앞선 종료에서 카드 쓰기가 실패해 남은 다른 세션 메시지도 이번 카드에 같이 들어간다
        long earlier = jdbc.queryForObject(
                "INSERT INTO connections (user_id, character_id, ended_at, end_type)"
                        + " VALUES (?, 1, now(), 'AUTO_CLOSED') RETURNING id",
                Long.class,
                userId);
        jdbc.update(
                "INSERT INTO chat_messages (conversation_id, connection_id, request_id, sender, content)"
                        + " VALUES (?, ?, ?, 'USER', '지난번 남은 말')",
                conversationId,
                earlier,
                UUID.randomUUID());
        // 카드는 최근 recap-max(2)장만 남는다
        for (long s = 1; s <= 3; s++) {
            jdbc.update(
                    "INSERT INTO conversation_recaps (conversation_id, connection_id, content) VALUES (?, ?, ?)",
                    conversationId,
                    -s,
                    "옛 카드 " + s);
        }

        SessionClosing closing = new SessionClosing(sessionId, userId, CHARACTER_ID, "채린", "NORMAL", 3300, null);
        SessionClosingHandler.Draft draft = closingHandler.draft(closing); // 공부 종료처럼 트랜잭션 밖에서 먼저
        assertThat(jdbc.queryForObject(
                        "SELECT count(*) FROM conversation_recaps WHERE conversation_id = ?",
                        Integer.class,
                        conversationId))
                .isEqualTo(3); // 초안은 DB에 쓰지 않는다
        // 초안을 만든 뒤에 들어온 말은 카드에 안 들어갔으므로 지우지 않는다 (다음 종료 카드로)
        jdbc.update(
                "INSERT INTO chat_messages (conversation_id, connection_id, request_id, sender, content)"
                        + " VALUES (?, ?, ?, 'USER', '초안 뒤에 온 말')",
                conversationId,
                sessionId,
                UUID.randomUUID());
        String closingLine = closingHandler.close(closing, draft);

        assertThat(closingLine).isEqualTo("(가짜 완료 대사) 오늘 수고했어."); // LLM이 만든 것 (대체 문구가 아님)
        List<String> cards = jdbc.queryForList(
                "SELECT content FROM conversation_recaps WHERE conversation_id = ? ORDER BY id DESC",
                String.class,
                conversationId);
        assertThat(cards).hasSize(2).containsExactly(cards.getFirst(), "옛 카드 3");
        // 머리말(날짜 · 공부 시간)은 코드가 붙인다. Fake 요약은 입력 앞부분을 돌려준다
        assertThat(cards.getFirst()).matches("\\d{2}/\\d{2} 55분, \\(가짜 요약\\) <아는 사실>.*");
        // 2026-11-23 6단계: 지우지 않고 카드에 넣은 표시만 (32 대화방 기록). 초안 뒤에 온 말은 다음 카드로
        assertThat(jdbc.queryForList(
                        "SELECT content FROM chat_messages WHERE conversation_id = ? AND recapped_at IS NULL",
                        String.class,
                        conversationId))
                .containsExactly("초안 뒤에 온 말");
        assertThat(jdbc.queryForObject(
                        "SELECT count(*) FROM chat_messages WHERE conversation_id = ?", Integer.class, conversationId))
                .isEqualTo(4);
    }

    private void event(long eventId, String type, boolean firstFocus, boolean afterBreak) {
        when(sessionQuery.findEvent(sessionId, eventId))
                .thenReturn(Optional.of(
                        new SessionEventInfo(eventId, sessionId, type, Instant.now(), firstFocus, afterBreak)));
    }

    private ResultActions react(long eventId, String body) throws Exception {
        return mvc.perform(post("/api/connections/{sessionId}/events/{eventId}/reaction", sessionId, eventId)
                .with(jwt().jwt(j -> j.subject(String.valueOf(userId))))
                .contentType(MediaType.APPLICATION_JSON)
                .content(body));
    }

    // --- 32 대화방 기록 · 31 hasConversation (2026-11-23 6단계) ---

    @Test
    void chatRoomShowsOnlyAnsweredTurnsOfThisUser() throws Exception {
        UUID answered = UUID.randomUUID();
        send(answered, "파이팅").andExpect(status().isOk());
        long conversationId = jdbc.queryForObject("SELECT id FROM conversations WHERE user_id = ?", Long.class, userId);
        // 답장을 못 받은 사용자 말 (답장 만드는 중 · 처리 중 서버가 죽음)은 대화방에 안 보인다
        jdbc.update(
                "INSERT INTO chat_messages (conversation_id, connection_id, request_id, sender, content)"
                        + " VALUES (?, ?, ?, 'USER', '답 없는 말')",
                conversationId,
                sessionId,
                UUID.randomUUID());
        // 다른 사용자의 대화방은 섞이지 않는다
        long other = jdbc.queryForObject(
                "INSERT INTO users (nickname, email, password) VALUES ('다른', ?, 'x') RETURNING id",
                Long.class,
                UUID.randomUUID() + "@dialogue.test");
        long otherConversation = jdbc.queryForObject(
                "INSERT INTO conversations (user_id, character_id) VALUES (?, 1) RETURNING id", Long.class, other);
        jdbc.update(
                "INSERT INTO chat_messages (conversation_id, connection_id, request_id, sender, content)"
                        + " VALUES (?, ?, ?, 'CHARACTER', '남의 답장')",
                otherConversation,
                sessionId,
                UUID.randomUUID());

        mvc.perform(get("/api/mates/{id}/messages", CHARACTER_ID)
                        .with(jwt().jwt(j -> j.subject(String.valueOf(userId)))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.messages.length()").value(2))
                .andExpect(jsonPath("$.data.messages[0].sender").value("MATE"))
                .andExpect(jsonPath("$.data.messages[1].sender").value("USER"))
                .andExpect(jsonPath("$.data.messages[1].content").value("파이팅"))
                .andExpect(jsonPath("$.data.messages[1].requestId").value(answered.toString()))
                .andExpect(jsonPath("$.data.nextCursor").value(nullValue()));
        mvc.perform(get("/api/mates/{id}/messages", CHARACTER_ID)
                        .param("cursor", "abc")
                        .with(jwt().jwt(j -> j.subject(String.valueOf(userId)))))
                .andExpect(status().isBadRequest());
    }

    @Test
    void hasConversationNeedsAnAnsweredTurn() throws Exception {
        mvc.perform(get("/api/mates/{id}", CHARACTER_ID).with(jwt().jwt(j -> j.subject(String.valueOf(userId)))))
                .andExpect(jsonPath("$.data.hasConversation").value(false));
        when(messageCounter.countReply(sessionId)).thenReturn(false); // 답하는 사이 끝남 → 답장 없음
        send(UUID.randomUUID(), "다 했다").andExpect(status().isConflict());
        mvc.perform(get("/api/mates/{id}", CHARACTER_ID).with(jwt().jwt(j -> j.subject(String.valueOf(userId)))))
                .andExpect(jsonPath("$.data.hasConversation").value(false));
        when(messageCounter.countReply(sessionId)).thenReturn(true);
        send(UUID.randomUUID(), "파이팅").andExpect(status().isOk());
        mvc.perform(get("/api/mates/{id}", CHARACTER_ID).with(jwt().jwt(j -> j.subject(String.valueOf(userId)))))
                .andExpect(jsonPath("$.data.hasConversation").value(true));
    }

    private ResultActions send(UUID requestId, String content) throws Exception {
        return mvc.perform(post("/api/connections/{sessionId}/messages", sessionId)
                .with(jwt().jwt(j -> j.subject(String.valueOf(userId))))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"requestId\":\"" + requestId + "\",\"characterId\":" + CHARACTER_ID + ",\"content\":\""
                        + content + "\",\"inputType\":\"QUICK\"}"));
    }

    private int rows(UUID requestId) {
        return jdbc.queryForObject("SELECT count(*) FROM chat_messages WHERE request_id = ?", Integer.class, requestId);
    }
}
