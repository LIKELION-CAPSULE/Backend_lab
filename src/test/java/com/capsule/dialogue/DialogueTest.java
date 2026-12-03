package com.capsule.dialogue;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.endsWith;
import static org.hamcrest.Matchers.in;
import static org.hamcrest.Matchers.nullValue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.asyncDispatch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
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
import com.capsule.dialogue.client.Llm;
import com.capsule.dialogue.client.LlmGateway;
import com.capsule.dialogue.config.CharacterContentSeeder;
import com.capsule.dialogue.config.DialogueProperties;
import com.capsule.dialogue.dto.EpisodesResponse;
import com.capsule.dialogue.dto.InputType;
import com.capsule.dialogue.dto.LlmPurpose;
import com.capsule.dialogue.dto.MessageRequest;
import com.capsule.dialogue.service.CharacterContents;
import com.capsule.dialogue.service.DialogueService;
import com.capsule.dialogue.service.VoiceStream.AudioEnd;
import com.capsule.relation.api.RelationCommands;
import com.capsule.relation.api.RelationQuery;
import com.capsule.relation.api.RelationTypes.AffinityChange;
import com.capsule.relation.api.RelationTypes.ChatScore;
import com.capsule.relation.api.RelationTypes.RelationView;
import com.capsule.session.api.ConnectionMessageCounter;
import com.capsule.session.api.ConnectionOpeningHandler;
import com.capsule.session.api.SessionClosingHandler;
import com.capsule.session.api.SessionQuery;
import com.capsule.session.api.SessionTypes.SessionClosing;
import com.capsule.session.api.SessionTypes.SessionEventInfo;
import com.capsule.session.api.SessionTypes.SessionInfo;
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
 * 캐릭터 1은 채린 설정(메이트)을 파일에서 바로 준다(베타는 메이트만, ADR 0051). 공통 고정 대사 · 설정 없는 캐릭터의 대체 대사를 보는
 * 테스트만 설정을 뺀다({@link #noProfile}). RETURN만 LLM 반응으로 켜서 고정 대사와 LLM 대사 두 길을 다 본다.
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

    @MockitoBean // 캐릭터 설정을 DB에 불러오지 않는다: 메이트 설정은 setUp이 파일에서 바로 준다 (다른 테스트의 실험실 저장과 안 섞이게)
    CharacterContentSeeder seeder;

    @MockitoBean
    ReactionQuery reactionQuery;

    @MockitoBean
    RelationQuery relationQuery;

    @MockitoBean
    RelationCommands relationCommands;

    @MockitoBean // 시드 메이트에 배경 데이터를 넣지 않으려고 (실제 조회는 content BackgroundQueryTest)
    BackgroundQuery backgroundQuery;

    @MockitoSpyBean
    LlmGateway llm;

    @MockitoSpyBean
    Decider decider;

    @MockitoSpyBean
    com.capsule.common.ratelimit.RateLimiter rateLimiter;

    @MockitoSpyBean
    CharacterContents characterContents;

    @Autowired
    MockMvc mvc;

    @Autowired
    org.springframework.data.redis.core.StringRedisTemplate redis;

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

    @Autowired
    DialogueService dialogue;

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
                .thenReturn(Optional.of(new SessionInfo(sessionId, userId, CHARACTER_ID, Instant.now(), null)));
        when(messageCounter.countReply(sessionId)).thenReturn(true);
        when(characterQuery.find(CHARACTER_ID))
                .thenReturn(Optional.of(new CharacterInfo(CHARACTER_ID, "채린", null, List.of("츤데레"), "짝꿍", true, null)));
        when(reactionQuery.pick(anyLong(), anyString(), any())).thenReturn(Reaction.NONE);
        when(relationQuery.view(userId, CHARACTER_ID)).thenReturn(view(1, 80));
        when(relationQuery.stage(userId, CHARACTER_ID)).thenReturn(1); // 친밀도 1단계 (미리 쓴 대사 · 장면의 기준)
        doReturn(Optional.of(CharacterContentSeeder.load("chaerin", CHARACTER_ID)))
                .when(characterContents)
                .find(CHARACTER_ID);
    }

    /** Fake 공급자의 답장 꼬리. 앞부분은 마지막 메시지(상황 카드 + 이번 말)의 머리라 테스트마다 다르다 */
    private static final String FAKE_TAIL = "… 그렇구나. 나도 그래.";

    /** 에피소드 설정이 없는 캐릭터로: 공통 고정 대사(fixed.lines)와 LLM 없는 대체 대사를 본다 */
    private void noProfile() {
        doReturn(Optional.empty()).when(characterContents).find(CHARACTER_ID);
    }

    /** 관계 단계(stage)와 호감도만 의미 있는 조회 결과 */
    private static RelationView view(int stage, int points) {
        return new RelationView(CHARACTER_ID, 1, points, 0, stage, "단계" + stage, 0);
    }

    private static AffinityChange change(int delta, int points) {
        return new AffinityChange(delta, points, 1, false, 1, "단계1");
    }

    // --- 19 이벤트 반응 ---

    @Test
    void idleTalkGetsAnIdleLineAndMotionFollowsEmotion() throws Exception {
        // 말 걸기 (18 IDLE_TALK → 19 IDLE, J-20): 이 테스트는 LLM 반응을 RETURN만 켜서 미리 쓴 IDLE 대사가 나온다
        noProfile();
        event(10, "IDLE_TALK");
        when(reactionQuery.pick(CHARACTER_ID, "HAPPY", null))
                .thenReturn(new Reaction(
                        new MotionRef("TapBody", "motions/wave.motion3.json"),
                        new ExpressionRef("웃음", "exp/smile.exp3.json")));
        UUID requestId = UUID.randomUUID();
        // 보이스 20을 낼 출석분 (53 버튼. 크레딧 조회는 출석분을 주지 않는다)
        mvc.perform(post("/api/attendance/check-in").with(jwt().jwt(j -> j.subject(String.valueOf(userId)))))
                .andExpect(status().isCreated());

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
        // 반응 대사는 대화에 남는다 (ADR 0047): 다음 답장이 메이트가 방금 건 말을 안다. 대화방 기록(32)에도 trigger와 나온다 (2026-12-01)
        assertThat(jdbc.queryForObject(
                        "select count(*) from chat_messages where connection_id = ? and reaction = 'IDLE' and sender = 'CHARACTER'",
                        Integer.class,
                        sessionId))
                .isEqualTo(1);
        mvc.perform(get("/api/mates/" + CHARACTER_ID + "/messages")
                        .with(jwt().jwt(j -> j.subject(String.valueOf(userId)))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.messages.length()").value(1))
                .andExpect(jsonPath("$.data.messages[0].sender").value("MATE"))
                .andExpect(jsonPath("$.data.messages[0].trigger").value("IDLE"));
    }

    @Test
    void awayIntensityGoesToLineNotMotion() throws Exception {
        noProfile();
        event(11, "AWAY");

        react(11, "{\"requestId\":\"" + UUID.randomUUID() + "\",\"intensity\":2}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.characters[0].content").value(in(List.of("아직이야? 기다리고 있을게.", "언제 와?"))))
                .andExpect(jsonPath("$.data.characters[0].emotion").value("SAD"))
                .andExpect(jsonPath("$.data.characters[0].motion").value(nullValue()));
        verify(reactionQuery).pick(CHARACTER_ID, "SAD", null);
    }

    @Test
    void awayIntensityOutOfRangeIsRejected() throws Exception {
        event(16, "AWAY");
        for (int intensity : new int[] {0, 4}) {
            react(16, "{\"requestId\":\"" + UUID.randomUUID() + "\",\"intensity\":" + intensity + "}")
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
        }
    }

    @Test
    void fixedLineFollowsRelationLevel() throws Exception {
        noProfile();
        event(15, "AWAY");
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
        noProfile();
        event(12, "IDLE_TALK");

        react(12, "{\"requestId\":\"" + UUID.randomUUID() + "\",\"intensity\":3}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.characters[0].content")
                        .value(in(List.of("조용하네. 뭐 하고 있어?", "나 심심해. 얘기 좀 하자."))));
        verify(reactionQuery).pick(CHARACTER_ID, "HAPPY", null);
    }

    @Test
    void llmReactionIsGeneratedAndLogged() throws Exception {
        event(14, "RETURN");

        react(14, "{\"requestId\":\"" + UUID.randomUUID() + "\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.characters[0].content").value(org.hamcrest.Matchers.startsWith("(가짜 반응)")))
                // 구조화 출력(ADR 0050): Fake는 표정 enum의 첫 값(채린 '삐짐')을 준다
                .andExpect(jsonPath("$.data.characters[0].emotion").value("삐짐"))
                .andExpect(jsonPath("$.data.characters[0].fallback").value(false));
        // 고정 블록은 mate.system 하나 (ADR 0047)
        assertThat(jdbc.queryForObject(
                        "SELECT count(*) FROM llm_usages WHERE connection_id = ? AND purpose = 'REACTION'"
                                + " AND source = 'APP' AND status = 'OK' AND cardinality(prompt_version_ids) = 1",
                        Integer.class,
                        sessionId))
                .isEqualTo(1);
    }

    @Test
    void slowLlmReactionFallsBackToFixedLineWithoutEmotion() throws Exception {
        event(13, "RETURN");
        when(relationQuery.stage(userId, CHARACTER_ID)).thenReturn(1);
        doAnswer(invocation -> {
                    Thread.sleep(8_000); // llm-budget(7초)보다 길게
                    return invocation.callRealMethod();
                })
                .when(llm)
                .complete(any(), any(), any(), any(), any(), any());

        // 채린 1단계 RETURN 미리 쓴 대사 (profile.yml lines)
        react(13, "{\"requestId\":\"" + UUID.randomUUID() + "\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.characters[0].content").value(in(List.of("왔네.", "왔어? 뭐, 안 기다렸어."))))
                .andExpect(jsonPath("$.data.characters[0].emotion").value(nullValue()))
                .andExpect(jsonPath("$.data.characters[0].motion").value(nullValue()))
                .andExpect(jsonPath("$.data.characters[0].fallback").value(true));
        verify(reactionQuery, never()).pick(anyLong(), anyString(), any()); // 감정이 없으면 동작 없음
    }

    @Test
    void characterWithoutEpisodesGetsScriptedReactionWithoutLlm() throws Exception {
        // 에피소드 설정이 없는 캐릭터는 LLM trigger여도 LLM 없이 공통 고정 대사 (공통 reaction.system 프롬프트는 지움, ADR 0051)
        noProfile();
        event(17, "RETURN");
        react(17, "{\"requestId\":\"" + UUID.randomUUID() + "\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.characters[0].content").value(in(List.of("왔네.", "돌아왔구나."))))
                .andExpect(jsonPath("$.data.characters[0].fallback").value(false));
        verify(llm, never()).complete(any(), any(), any(), any(), any(), any());
    }

    @Test
    void aResentReactionReturnsTheSavedLineWithoutCallingTheLlmAgain() throws Exception {
        // 같은 requestId로 다시 부르면 LLM · 음성을 다시 돌리지 않는다: 돌리면 반응 음성을 크레딧 한 번으로 계속 받았다 (12/2 보안 점검)
        event(15, "RETURN");
        String body = "{\"requestId\":\"" + UUID.randomUUID() + "\"}";
        String first = react(15, body)
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsString();
        react(15, body)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.characters[0].content")
                        .value(com.jayway.jsonpath.JsonPath.<String>read(first, "$.data.characters[0].content")))
                .andExpect(jsonPath("$.data.characters[0].emotion").value(nullValue()));
        verify(llm, times(1)).complete(eq(LlmPurpose.REACTION), any(), any(), any(), any(), any());
    }

    @Test
    void reactionsOverTheLimitInAMinuteAreRejected() throws Exception {
        noProfile(); // LLM 없이 미리 쓴 대사로 (횟수만 본다)
        event(16, "RETURN");
        for (int i = 0; i < 10; i++)
            react(16, "{\"requestId\":\"" + UUID.randomUUID() + "\"}").andExpect(status().isOk());
        react(16, "{\"requestId\":\"" + UUID.randomUUID() + "\"}")
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.code").value("TOO_MANY_REQUESTS"));
    }

    @Test
    void aReactionForAConnectionThatEndedMeanwhileIsNotSaved() throws Exception {
        // 대사를 만드는 사이 연결이 끝남: 끝난 연결에 반응 줄 · 대화 상태를 남기지 않고 409
        noProfile();
        event(18, "RETURN");
        SessionInfo open = new SessionInfo(sessionId, userId, CHARACTER_ID, Instant.now(), null);
        SessionInfo ended = new SessionInfo(sessionId, userId, CHARACTER_ID, Instant.now(), Instant.now());
        when(sessionQuery.find(sessionId)).thenReturn(Optional.of(open), Optional.of(ended));

        react(18, "{\"requestId\":\"" + UUID.randomUUID() + "\"}")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CONNECTION_ENDED"));
        assertThat(jdbc.queryForObject(
                        "SELECT count(*) FROM chat_messages WHERE connection_id = ? AND reaction IS NOT NULL",
                        Integer.class,
                        sessionId))
                .isZero();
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
                .thenReturn(Optional.of(new SessionInfo(sessionId, userId + 1, CHARACTER_ID, Instant.now(), null)));
        react(99, body)
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("CONNECTION_NOT_FOUND"));

        when(sessionQuery.find(sessionId))
                .thenReturn(
                        Optional.of(new SessionInfo(sessionId, userId, CHARACTER_ID, Instant.now(), Instant.now())));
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
                .andExpect(jsonPath("$.data.content").value(endsWith(FAKE_TAIL)))
                // 구조화 출력(ADR 0050): Fake는 표정 enum의 첫 값(채린 '삐짐'). 반응 표가 비어 motion · expression은 null
                .andExpect(jsonPath("$.data.emotion").value("삐짐"))
                .andExpect(jsonPath("$.data.motion").value(nullValue()))
                .andExpect(jsonPath("$.data.expression").value(nullValue()))
                .andExpect(jsonPath("$.data.affinity.delta").value(1))
                .andExpect(jsonPath("$.data.affinity.points").value(81))
                .andExpect(jsonPath("$.data.fallback").value(false))
                .andExpect(jsonPath("$.data.audioBase64").value(nullValue()));
        assertThat(rows(requestId)).isEqualTo(2);
        // 호출 기록: 서비스 호출은 원문을 남기지 않는다(log-content=false), 쓴 프롬프트 버전(mate.system 하나)은 남긴다
        assertThat(jdbc.queryForObject(
                        "SELECT count(*) FROM llm_usages WHERE connection_id = ? AND purpose = 'CHAT' AND provider = 'fake'"
                                + " AND request IS NULL AND cardinality(prompt_version_ids) = 1",
                        Integer.class,
                        sessionId))
                .isEqualTo(1);
    }

    @Test
    void characterWithoutEpisodesAnswersWithTheFallbackLineWithoutLlm() throws Exception {
        // 에피소드 설정이 없는 캐릭터: LLM을 부르지 않고 공통 대체 대사 (공통 프롬프트 SIMPLE은 지움, ADR 0051)
        noProfile();
        UUID requestId = UUID.randomUUID();
        when(relationCommands.applyChatScore(userId, CHARACTER_ID, sessionId, requestId, ChatScore.none()))
                .thenReturn(change(0, 80));
        send(requestId, "안녕")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.content").value("미안, 잠깐 딴생각했어. 다시 말해줄래?"))
                .andExpect(jsonPath("$.data.fallback").value(true))
                .andExpect(jsonPath("$.data.emotion").value(nullValue()))
                // 대체 대사는 한 줄에 표정 없음 (명세 20 lines)
                .andExpect(jsonPath("$.data.lines.length()").value(1))
                .andExpect(jsonPath("$.data.lines[0].content").value("미안, 잠깐 딴생각했어. 다시 말해줄래?"))
                .andExpect(jsonPath("$.data.lines[0].expression").value(nullValue()));
        verify(llm, never()).complete(eq(LlmPurpose.CHAT), any(), any(), any(), any(), any());
        assertThat(rows(requestId)).isEqualTo(2);
        // 대체 대사는 숨긴 칸에 표시된다: 지난 만남 카드 · 프롬프트에 메이트가 한 말로 들어가지 않게 (12/1 사고 뒤)
        assertThat(jdbc.queryForObject(
                        "SELECT aside FROM chat_messages WHERE request_id = ? AND sender = 'CHARACTER'",
                        String.class,
                        requestId))
                .isEqualTo(com.capsule.dialogue.service.MateScene.FALLBACK);
    }

    @Test
    void streamWaitsWhileTokensFlowEvenIfTheFirstCandidateIsNotDoneBySevenSeconds() throws Exception {
        // 토큰은 오는데 a가 7초 안에 다 안 왔다(느린 공급자): 대체 대사로 바꾸지 않고 기다린다. 대체 대사는 글자가 하나도 안 왔을 때만
        // (12/2 개발 서버: a를 기다리는 사이 마감이 걸려 가끔 "잠깐 놓쳤어"가 나갔다)
        String half = "{\"a\":{\"expression\":\"웃음\",\"line\":\"잠깐";
        String full = "{\"a\":{\"expression\":\"웃음\",\"line\":\"잠깐만 기다려.\",\"narration\":\"\"},"
                + "\"b\":{\"expression\":\"웃음\",\"line\":\"응.\",\"narration\":\"\"}}";
        doAnswer(invocation -> {
                    java.util.function.Consumer<String> onText = invocation.getArgument(4);
                    if (invocation.getArgument(0) != LlmPurpose.CHAT || onText == null)
                        return invocation.callRealMethod();
                    onText.accept(half);
                    Thread.sleep(8_000);
                    onText.accept(full);
                    return new Llm.Result(full, null, 0L, 0, "end_turn");
                })
                .when(llm)
                .complete(any(), any(), any(), any(), any(), any());
        UUID requestId = UUID.randomUUID();
        when(relationCommands.applyChatScore(eq(userId), eq(CHARACTER_ID), eq(sessionId), eq(requestId), any()))
                .thenReturn(change(0, 80));

        String body = streamed(requestId, "이거 어려워", MediaType.TEXT_EVENT_STREAM);
        assertThat(body).contains("\"content\":\"잠깐만 기다려.\"").contains("\"fallback\":false");
    }

    @Test
    void replyNeverChangesTheBackground() throws Exception {
        // 배경은 연결 시작(16)에서 정한 장면 배경 그대로 (명세 20 '배경', ADR 0041 · 0051): 답장으로 고르지도 바꾸지도 않는다
        UUID requestId = UUID.randomUUID();
        when(relationCommands.applyChatScore(eq(userId), eq(CHARACTER_ID), eq(sessionId), eq(requestId), any()))
                .thenReturn(change(0, 80));
        send(requestId, "카페 가자")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.fallback").value(false))
                .andExpect(jsonPath("$.data.background").value(nullValue()));
        verify(backgroundQuery, never()).backgrounds(anyLong());
        assertThat(jdbc.queryForObject("SELECT background_code FROM connections WHERE id = ?", String.class, sessionId))
                .isNull();
    }

    @Test
    void connectionStartFixesTheSceneAndGivesItsBackground() throws Exception {
        // 16 연결 시작이 부르는 자리 (ADR 0041): 장면을 이 연결에 고정하고 그 장면의 배경 · 의상. 친밀도 1이면 EP01
        when(relationQuery.stage(userId, CHARACTER_ID)).thenReturn(1);
        // 연결 기록(22 · 23)은 읽기만: 장면을 고정하기 전이면 NONE이고, 행을 만들지 않는다
        assertThat(openingHandler.fixed(sessionId, CHARACTER_ID)).isEqualTo(ConnectionOpeningHandler.Opening.NONE);

        // 첫마디(16 greeting.line)는 그 장면의 '최초 연결 시' 대사를 사용자마다 돌려 쓴다 (표정을 비운 대사는 null)
        ConnectionOpeningHandler.Opening first = openingHandler.open(sessionId, userId, CHARACTER_ID);
        assertThat(first.withIntro(null))
                .isEqualTo(new ConnectionOpeningHandler.Opening(
                        "EP01", "classroom_sunset", "school_uniform", "왔냐. 늦었잖아. 빨리 앉기나 해.", null));
        // 이 장면으로 처음 연결 → 도입 나레이션 (16 intro, 2026-12-03). 문단은 빈 줄, 끝 줄바꿈 없음. 프롬프트에는 안 들어간다
        assertThat(first.intro()).startsWith("종례가 끝난 지 한 시간째.").contains("\n\n").doesNotEndWith("\n");
        assertThat(jdbc.queryForObject(
                        "SELECT episode_code FROM mate_connection_episodes WHERE connection_id = ?",
                        String.class,
                        sessionId))
                .isEqualTo("EP01");
        // 고정한 뒤의 기록은 같은 장면 · 의상 (첫마디는 없다)
        assertThat(openingHandler.fixed(sessionId, CHARACTER_ID))
                .isEqualTo(new ConnectionOpeningHandler.Opening("EP01", "classroom_sunset", "school_uniform"));
        // 첫마디는 대화에 남는다 (19 반응과 같은 꼴, ADR 0053): 안 남기면 첫 사용자 말에 다시 인사했다. 32 기록에는 안 나간다
        assertThat(jdbc.queryForList(
                        "SELECT content, aside FROM chat_messages WHERE connection_id = ? AND reaction = 'GREETING'",
                        sessionId))
                .singleElement()
                .satisfies(row -> {
                    assertThat(row.get("content")).isEqualTo("왔냐. 늦었잖아. 빨리 앉기나 해.");
                    assertThat(row.get("aside")).isEqualTo("상황: 상대와 영상통화가 막 연결됐다");
                });
        mvc.perform(get("/api/mates/" + CHARACTER_ID + "/messages")
                        .with(jwt().jwt(j -> j.subject(String.valueOf(userId)))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.messages.length()").value(1))
                .andExpect(jsonPath("$.data.messages[0].trigger").value("GREETING")); // 2026-12-01: 첫마디도 32에
        // 연결 중에 친밀도가 올라도 이어하기(17)에서 다시 부르면 같은 장면 (다음 연결부터 바뀜)
        when(relationQuery.stage(userId, CHARACTER_ID)).thenReturn(5);
        ConnectionOpeningHandler.Opening again = openingHandler.open(sessionId, userId, CHARACTER_ID);
        assertThat(again.episode()).isEqualTo("EP01");
        // 친밀도가 5여도 장면이 EP01이면 EP01의 인사 (다음 줄로 돌아감)
        assertThat(again.greeting()).isEqualTo("왔냐. 교실에 나 혼자 남은 거 안 보여?");
        // 이어하기가 다시 불러도 첫마디 행은 하나 (연결마다 고정 requestId), 처음 것 그대로
        assertThat(jdbc.queryForList(
                        "SELECT content FROM chat_messages WHERE connection_id = ? AND reaction = 'GREETING'",
                        sessionId))
                .singleElement()
                .extracting(row -> row.get("content"))
                .isEqualTo("왔냐. 늦었잖아. 빨리 앉기나 해.");
        // 첫 답장의 LLM 대화는 "(방금 일어난 일: 막 연결됐다)" 사용자 차례 + 메이트 첫마디로 시작한다: 다시 인사하지 않게
        UUID requestId = UUID.randomUUID();
        when(relationCommands.applyChatScore(eq(userId), eq(CHARACTER_ID), eq(sessionId), eq(requestId), any()))
                .thenReturn(change(0, 80));
        send(requestId, "나 왔어").andExpect(status().isOk());
        verify(llm)
                .complete(
                        eq(LlmPurpose.CHAT),
                        any(),
                        argThat((List<Llm.ChatTurn> turns) -> turns.get(0)
                                        .text()
                                        .equals(com.capsule.dialogue.service.PromptVars.SITUATION_PREFIX
                                                + "상대와 영상통화가 막 연결됐다)")
                                && turns.get(1).role().equals("assistant")
                                && turns.get(1).text().equals("왔냐. 늦었잖아. 빨리 앉기나 해.")),
                        any(),
                        any(),
                        any());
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
        assertThat(list.episodes().get(1).background()).isNull(); // night_classroom 미등록
        assertThat(list.episodes().getFirst().outfit()).isNull(); // 의상 미등록
        // 51 고르기: 열린 장면이면 언제든 (2026-12-03 PM 기획. 옛: 다 열린 뒤에만). 1단계: EP01만 열려 있다
        when(relationQuery.stage(userId, CHARACTER_ID)).thenReturn(1);
        assertThat(episodeService.list(userId, CHARACTER_ID).selectable()).isTrue();
        assertThat(episodeService.choose(userId, CHARACTER_ID, "EP01").current())
                .isEqualTo("EP01");
        assertThatThrownBy(() -> episodeService.choose(userId, CHARACTER_ID, "EP02"))
                .isInstanceOf(com.capsule.common.error.ApiException.class)
                .extracting(e -> ((com.capsule.common.error.ApiException) e).code())
                .isEqualTo("EPISODE_LOCKED");
        // 3단계: 고른 EP01이 열려 있으니 다음 연결은 EP01 (고르지 않았으면 마지막으로 열린 EP03), EP04는 아직 잠김
        when(relationQuery.stage(userId, CHARACTER_ID)).thenReturn(3);
        assertThat(episodeService.list(userId, CHARACTER_ID).current()).isEqualTo("EP01");
        assertThat(episodeService.choose(userId, CHARACTER_ID, "EP03").current())
                .isEqualTo("EP03");
        assertThatThrownBy(() -> episodeService.choose(userId, CHARACTER_ID, "EP04"))
                .isInstanceOf(com.capsule.common.error.ApiException.class)
                .extracting(e -> ((com.capsule.common.error.ApiException) e).code())
                .isEqualTo("EPISODE_LOCKED");
        assertThatThrownBy(() -> episodeService.choose(userId, CHARACTER_ID, "EP99"))
                .isInstanceOf(com.capsule.common.error.ApiException.class)
                .extracting(e -> ((com.capsule.common.error.ApiException) e).code())
                .isEqualTo("EPISODE_NOT_FOUND");
        // 16 intro 도입 나레이션: 이 사용자가 이 장면으로 처음 연결할 때만. 같은 연결을 다시 열어도(17) 그대로, 두 번째 연결부터 null (서버 기준)
        when(relationQuery.stage(userId, CHARACTER_ID)).thenReturn(1); // 고른 EP03은 잠겨 있어 EP01
        assertThat(openingHandler.open(sessionId, userId, CHARACTER_ID).intro()).startsWith("종례가 끝난 지 한 시간째.");
        String endedConnection = "INSERT INTO connections (user_id, character_id, ended_at, end_type)"
                + " VALUES (?, 1, now(), 'NORMAL') RETURNING id"; // 사용자당 진행 중 연결은 하나라 끝난 행으로
        long second = jdbc.queryForObject(endedConnection, Long.class, userId);
        assertThat(openingHandler.open(second, userId, CHARACTER_ID).intro()).isNull();
        // 나중에 다른 장면을 처음 고르면 그 장면의 나레이션 (다 열린 뒤 옛 장면을 처음 골라도 같다)
        when(relationQuery.stage(userId, CHARACTER_ID)).thenReturn(3);
        long third = jdbc.queryForObject(endedConnection, Long.class, userId);
        assertThat(openingHandler.open(third, userId, CHARACTER_ID))
                .satisfies(o -> assertThat(o.episode()).isEqualTo("EP03"))
                .satisfies(o -> assertThat(o.intro()).startsWith("토요일 오후 두 시."));
        when(relationQuery.stage(userId, CHARACTER_ID)).thenReturn(1);
        // 에피소드 설정이 없는 캐릭터면 모두 null (메이트 기본 배경 · 모델)
        noProfile();
        assertThat(openingHandler.open(sessionId, userId, CHARACTER_ID))
                .isEqualTo(ConnectionOpeningHandler.Opening.NONE);
    }

    // --- 28 메시지 스트리밍 ---

    @Test
    void streamMessageSendsReplyThenDone() throws Exception {
        UUID requestId = UUID.randomUUID();
        when(relationCommands.applyChatScore(eq(userId), eq(CHARACTER_ID), eq(sessionId), eq(requestId), any()))
                .thenReturn(change(1, 81));

        String body = streamed(requestId, "이거 너무 어려워", MediaType.TEXT_EVENT_STREAM);
        // 대사가 먼저 reply로, 끝에 20번 응답 전체가 done으로 (Fake 공급자는 원문을 한 번에 넘긴다)
        assertThat(body).contains("event:reply\ndata:{\"content\":\"「").contains(FAKE_TAIL + "\",\"narration\":null}");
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
                .complete(any(), any(), any(), any(), any(), any());
        UUID requestId = UUID.randomUUID();
        when(relationCommands.applyChatScore(userId, CHARACTER_ID, sessionId, requestId, ChatScore.none()))
                .thenReturn(change(0, 80));

        String body = streamed(requestId, "이거 어려워", MediaType.TEXT_EVENT_STREAM);
        // 첫 대사가 마감(7초) 안에 안 왔으니 reply 없이 대체 대사(채린 REPLY_FALLBACK) done 한 번 (늦게 온 글은 보내지 않는다)
        assertThat(body).doesNotContain("event:reply");
        assertThat(body).contains("\"content\":\"응? 잠깐 딴생각했어. 다시 말해 봐.\"").contains("\"fallback\":true");
        verify(relationCommands).applyChatScore(userId, CHARACTER_ID, sessionId, requestId, ChatScore.none());
    }

    @Test
    void streamKeepsWaitingOnceTheFirstWordIsOut() throws Exception {
        // 첫 대사는 바로 나왔는데 끝나는 데 8초(마감 7초를 넘김): 이미 보인 글을 대체 대사로 바꾸지 않고 끝까지 기다린다
        doAnswer(invocation -> {
                    java.util.function.Consumer<String> onText = invocation.getArgument(4);
                    if (invocation.getArgument(0) != LlmPurpose.CHAT || onText == null)
                        return invocation.callRealMethod();
                    // 후보 둘 (ADR 0057): a가 다 오면(b 칸이 시작되면) 그때부터 흘린다
                    onText.accept("{\"a\":{\"expression\":\"웃음\",\"line\":\"잠깐만\"},\"b\":{\"expression\":\"");
                    Object result = invocation.callRealMethod(); // 게이트웨이는 시작할 때만 마감을 본다
                    Thread.sleep(8_000); // 스트림이 늦게 끝남
                    return result;
                })
                .when(llm)
                .complete(any(), any(), any(), any(), any(), any());
        UUID requestId = UUID.randomUUID();
        when(relationCommands.applyChatScore(eq(userId), eq(CHARACTER_ID), eq(sessionId), eq(requestId), any()))
                .thenReturn(change(0, 80));

        String body = streamed(requestId, "이거 어려워", MediaType.TEXT_EVENT_STREAM);
        assertThat(body).contains("event:reply\ndata:{\"content\":\"잠깐만\",\"narration\":null}");
        assertThat(body).contains(FAKE_TAIL + "\"").contains("\"fallback\":false");
    }

    @Test
    void streamWaitsForBWhenAIsDroppedInsteadOfFallingBack() throws Exception {
        // a가 존댓말(탈락)이면 화면에 안 보내고 b를 기다린다. 그 사이 7초 마감이 지나도 대체 대사로 바꾸지 않는다
        // (12/1 배포 직후: 벌점으로도 붙잡아 화면이 빈 채 마감에 걸려 거의 매 턴 "잠깐 놓쳤어"가 나갔다)
        String a =
                "{\"a\":{\"expression\":\"웃음\",\"line\":\"네, 알겠습니다.\",\"narration\":\"\"},\"b\":{\"expression\":\"웃음\",";
        String full = a + "\"line\":\"알았어.\",\"narration\":\"\"}}";
        doAnswer(invocation -> {
                    java.util.function.Consumer<String> onText = invocation.getArgument(4);
                    if (invocation.getArgument(0) != LlmPurpose.CHAT || onText == null)
                        return invocation.callRealMethod();
                    onText.accept(a);
                    Thread.sleep(8_000);
                    onText.accept(full);
                    return new Llm.Result(full, null, 0L, 0, "end_turn");
                })
                .when(llm)
                .complete(any(), any(), any(), any(), any(), any());
        UUID requestId = UUID.randomUUID();
        when(relationCommands.applyChatScore(eq(userId), eq(CHARACTER_ID), eq(sessionId), eq(requestId), any()))
                .thenReturn(change(0, 80));

        String body = streamed(requestId, "이거 어려워", MediaType.TEXT_EVENT_STREAM);
        assertThat(body)
                .doesNotContain("event:reply") // a는 화면에 안 나갔다
                .doesNotContain("알겠습니다")
                .contains("\"content\":\"알았어.\"")
                .contains("\"fallback\":false");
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

    @Test
    void complimentRaisesAffinityThroughThePolicyRead() throws Exception {
        // ADR 0058: 결정 모델이 태도를 COMPLIMENT로 읽으면 2026-11-07 점수표의 +2가 relation으로 간다 (기억 정리 질문은 그대로 가짜 결정 모델)
        doAnswer(invocation -> {
                    java.util.Map<String, ?> q = invocation.getArgument(1);
                    if (q.containsKey("attitude"))
                        return java.util.Map.of(
                                "attitude", new com.capsule.dialogue.client.Decider.Decision("COMPLIMENT", 0.9));
                    return invocation.callRealMethod();
                })
                .when(decider)
                .decide(anyString(), any(), any());
        UUID requestId = UUID.randomUUID();
        ChatScore plusTwo = new ChatScore(com.capsule.relation.api.RelationTypes.SignalType.COMPLIMENT, 2, 0);
        when(relationCommands.applyChatScore(userId, CHARACTER_ID, sessionId, requestId, plusTwo))
                .thenReturn(change(2, 82));
        send(requestId, "오늘 설명 진짜 잘했어, 너 똑똑하다")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.fallback").value(false))
                .andExpect(jsonPath("$.data.affinity.delta").value(2));
        verify(relationCommands).applyChatScore(userId, CHARACTER_ID, sessionId, requestId, plusTwo);
    }

    @Test
    void neutralTalkScoresZeroAndTheCallKeepsTheDailyTurnCount() throws Exception {
        // 호감도는 정책 읽기의 태도 문항에서 온다 (ADR 0058). 가짜 결정 모델은 첫 보기(NEUTRAL)를 고르니 0점 (= ChatScore.none()).
        // 0점이어도 applyChatScore는 부른다: 그날 대화 턴 +1(친밀도)과 잠금 순서(연결 → relation → 대화)를 지키려고
        UUID requestId = UUID.randomUUID();
        when(relationCommands.applyChatScore(userId, CHARACTER_ID, sessionId, requestId, ChatScore.none()))
                .thenReturn(change(0, 80));
        send(requestId, "고마워 진짜")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.fallback").value(false))
                .andExpect(jsonPath("$.data.affinity.delta").value(0));
        verify(relationCommands).applyChatScore(userId, CHARACTER_ID, sessionId, requestId, ChatScore.none());
        // 결정 모델은 기억 정리와 정책 읽기(v10: move · topic_status …)에만. 옛 신호 → 호감도 질문은 없다
        verify(decider, never())
                .decide(anyString(), argThat(q -> !q.containsKey("memory") && !q.containsKey("move")), any());
        assertThat(jdbc.queryForObject(
                        "SELECT signal FROM chat_messages WHERE connection_id = ? AND sender = 'USER'",
                        String.class,
                        sessionId))
                .isNull();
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
        send(UUID.randomUUID(), "나 밤에 그림이 잘 그려져").andExpect(status().isOk());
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
        // 메이트 답의 표정 칸(채린 표정 목록 안)이 감정 → 반응 표에서 모션 · 표정 (ADR 0044 · 0050). 표정은 문장마다 (명세 20 lines)
        doAnswer(inv -> inv.getArgument(0) == LlmPurpose.CHAT
                        ? new Llm.Result(
                                "{\"lines\":[{\"expression\":\"웃음\",\"line\":\"어렵긴 하지,\"},"
                                        + "{\"expression\":\"삐짐\",\"line\":\"그거.\"}],\"narration\":\"\"}",
                                null,
                                null,
                                0,
                                "end_turn")
                        : inv.callRealMethod())
                .when(llm)
                .complete(any(), any(), any(), any(), any(), any());
        when(reactionQuery.pick(CHARACTER_ID, "웃음", null))
                .thenReturn(new Reaction(
                        new MotionRef("Idle", "motions/nod.motion3.json"),
                        new ExpressionRef("웃음", "exp/smile.exp3.json")));
        when(reactionQuery.pick(CHARACTER_ID, "삐짐", null))
                .thenReturn(new Reaction(null, new ExpressionRef("삐짐", "exp/sulky.exp3.json")));

        send(UUID.randomUUID(), "이거 너무 어려워")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.content").value("어렵긴 하지, 그거."))
                .andExpect(jsonPath("$.data.emotion").value("웃음"))
                .andExpect(jsonPath("$.data.motion.file").value("motions/nod.motion3.json"))
                .andExpect(jsonPath("$.data.expression.name").value("웃음"))
                .andExpect(jsonPath("$.data.lines[*].content").value(contains("어렵긴 하지,", "그거.")))
                .andExpect(jsonPath("$.data.lines[*].emotion").value(contains("웃음", "삐짐")))
                .andExpect(jsonPath("$.data.lines[1].expression.file").value("exp/sulky.exp3.json"));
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
        verify(llm, never()).complete(any(), any(), any(), any(), any(), any());
    }

    @Test
    void resendWithSameRequestIdIsHandledOnce() throws Exception {
        UUID requestId = UUID.randomUUID();
        when(relationCommands.applyChatScore(eq(userId), eq(CHARACTER_ID), eq(sessionId), eq(requestId), any()))
                .thenReturn(change(1, 81));
        // 20 userMessageId · replyMessageId (2026-12-01): 32 messageId와 같은 값, 재전송이어도 같은 값
        send(requestId, "졸려")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.userMessageId").isNumber())
                .andExpect(jsonPath("$.data.replyMessageId").isNumber());
        long userMessageId = jdbc.queryForObject(
                "SELECT id FROM chat_messages WHERE request_id = ? AND sender = 'USER'", Long.class, requestId);
        long replyMessageId = jdbc.queryForObject(
                "SELECT id FROM chat_messages WHERE request_id = ? AND sender = 'CHARACTER'", Long.class, requestId);
        assertThat(replyMessageId).isGreaterThan(userMessageId);

        send(requestId, "졸려")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.userMessageId").value(userMessageId))
                .andExpect(jsonPath("$.data.replyMessageId").value(replyMessageId))
                .andExpect(jsonPath("$.data.content").value(endsWith(FAKE_TAIL)))
                .andExpect(jsonPath("$.data.affinity.delta").value(0))
                .andExpect(jsonPath("$.data.affinity.points").value(80));
        verify(llm, times(1)).complete(eq(LlmPurpose.CHAT), any(), any(), any(), any(), any());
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
    void aVoiceCutMidwayRefundsTheVoiceOnce() throws Exception {
        // 명세 28 '음성': 보이스 몫을 깎은 턴의 음성이 끝까지 못 나가면 20을 돌려준다, 같은 요청은 한 번
        UUID requestId = UUID.randomUUID();
        send(requestId, "파이팅").andExpect(status().isOk());
        jdbc.update(
                "UPDATE chat_messages SET voice_charged = true WHERE request_id = ? AND sender = 'CHARACTER'",
                requestId);
        var turn = dialogue.accept(userId, sessionId, quick(requestId)); // 이미 답한 턴

        dialogue.refundVoiceIfCut(turn, new AudioEnd(3, true)); // 끝까지 나감
        dialogue.refundVoiceIfCut(turn, new AudioEnd(1, false));
        dialogue.refundVoiceIfCut(turn, new AudioEnd(1, false));

        assertThat(jdbc.queryForList(
                        "SELECT title || ':' || change FROM credit_ledger WHERE user_id = ? AND type = 'REFUND'",
                        String.class,
                        userId))
                .containsExactly("보이스 환불 · 채린:20");
    }

    @Test
    void aCutVoiceThatWasNotChargedIsNotRefunded() throws Exception {
        UUID requestId = UUID.randomUUID();
        send(requestId, "파이팅").andExpect(status().isOk());
        dialogue.refundVoiceIfCut(dialogue.accept(userId, sessionId, quick(requestId)), new AudioEnd(0, false));

        assertThat(jdbc.queryForObject(
                        "SELECT count(*) FROM credit_ledger WHERE user_id = ? AND type = 'REFUND'",
                        Integer.class,
                        userId))
                .isZero();
    }

    /** send(requestId, "파이팅")과 같은 요청 (서비스를 바로 부를 때) */
    private MessageRequest quick(UUID requestId) {
        return new MessageRequest(requestId, CHARACTER_ID, "파이팅", InputType.QUICK, null, null);
    }

    @Test
    void aFailedLimitCheckLeavesNoUnansweredMessage() throws Exception {
        // 한도 검사가 실패(Redis 오류)해도 저장한 사용자 말을 지운다: 남으면 같은 requestId 재전송이 35초를 기다린다
        org.mockito.Mockito.doThrow(new org.springframework.data.redis.RedisConnectionFailureException("down"))
                .when(rateLimiter)
                .tryAcquire(argThat(k -> k.startsWith("rate:chat:")), org.mockito.ArgumentMatchers.anyInt(), any());
        UUID failed = UUID.randomUUID();
        send(failed, "파이팅").andExpect(status().isInternalServerError());
        assertThat(rows(failed)).isZero();
    }

    @Test
    void basicModeStopsAtTheDailyLimit() throws Exception {
        // 명세 20 '하루 상한': 기본 모드 하루 300번. 오늘 몫을 다 쓴 것으로 두고 한 번 더
        String key = "rate:chat-day:" + userId + ":" + java.time.LocalDate.now(java.time.ZoneId.of("Asia/Seoul"));
        redis.opsForValue().set(key, "300", java.time.Duration.ofMinutes(5));
        try {
            UUID rejected = UUID.randomUUID();
            send(rejected, "파이팅")
                    .andExpect(status().isTooManyRequests())
                    .andExpect(jsonPath("$.code").value("DAILY_CHAT_LIMIT"))
                    .andExpect(jsonPath("$.detail.resetAt").exists());
            assertThat(rows(rejected)).isZero();
        } finally {
            redis.delete(key);
        }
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
                .complete(any(), any(), any(), any(), any(), any());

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
                .andExpect(jsonPath("$.data.content").value(endsWith(FAKE_TAIL)));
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
                .complete(any(), any(), any(), any(), any(), any());
        UUID requestId = UUID.randomUUID();
        when(relationCommands.applyChatScore(userId, CHARACTER_ID, sessionId, requestId, ChatScore.none()))
                .thenReturn(change(0, 80));

        // 채린 REPLY_FALLBACK 미리 쓴 대사 (profile.yml lines)
        send(requestId, "이거 어려워")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.content").value("응? 잠깐 딴생각했어. 다시 말해 봐."))
                .andExpect(jsonPath("$.data.emotion").value(nullValue()))
                .andExpect(jsonPath("$.data.fallback").value(true))
                .andExpect(jsonPath("$.data.affinity.delta").value(0))
                .andExpect(jsonPath("$.data.affinity.points").value(80))
                .andExpect(jsonPath("$.data.background").value(nullValue()));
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
        verify(llm, times(1)).complete(eq(LlmPurpose.CHAT), any(), any(), any(), any(), any()); // 대화방 만들기 한 번뿐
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
                .andExpect(jsonPath("$.data.content").value(endsWith(FAKE_TAIL)));
        assertThat((System.nanoTime() - started) / 1_000_000).isLessThan(3_000); // 8초를 기다리지 않는다
        assertThat(rows(requestId)).isEqualTo(2);
    }

    @Test
    void sessionEndedWhileAnsweringLeavesNothingBehind() throws Exception {
        UUID requestId = UUID.randomUUID();
        // 요청을 받을 때는 진행 중, 답장을 저장하기 직전에는 끝남 (그사이 연결 끊기가 커밋됨 → 대화 수를 못 올림)
        when(messageCounter.countReply(sessionId)).thenReturn(false);

        send(requestId, "다 했다")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CONNECTION_ENDED"));
        assertThat(rows(requestId)).isZero(); // 답장도, 답을 못 받은 사용자 말도 남지 않는다
    }

    // --- 22 종료 때 마무리 ---

    @Test
    void closeWritesARecapCardMarksMessagesAndReturnsClosingLine() throws Exception {
        when(relationQuery.stage(userId, CHARACTER_ID)).thenReturn(1);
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

        SessionClosing closing = new SessionClosing(sessionId, userId, CHARACTER_ID, "채린", "NORMAL", 3300);
        SessionClosingHandler.Draft draft = closingHandler.draft(closing); // 연결 끊기처럼 트랜잭션 밖에서 먼저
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

        // 마무리 한마디는 LLM이 아니라 미리 쓴 대사: 채린 1단계 CLOSING 첫 줄 (ADR 0051)
        assertThat(closingLine).isEqualTo("내일도 늦으면 딸기우유 쏘는 거다. …조심히 가.");
        verify(llm, never()).complete(eq(LlmPurpose.CLOSING), any(), any(), any(), any());
        List<String> cards = jdbc.queryForList(
                "SELECT content FROM conversation_recaps WHERE conversation_id = ? ORDER BY id DESC",
                String.class,
                conversationId);
        assertThat(cards).hasSize(2).containsExactly(cards.getFirst(), "옛 카드 3");
        // 머리말(날짜 · 연결 시간)은 코드가 붙인다. Fake 요약은 입력 앞부분을 돌려준다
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

    @Test
    void silentConnectionWritesNoCardButMarksItsLines() {
        // 사용자가 한 마디도 안 한 연결: 첫마디 · 반응 대사만 남는다. 카드는 안 쓰고, 그 줄은 다음 연결 카드에 섞이지 않게 표시만
        when(relationQuery.stage(userId, CHARACTER_ID)).thenReturn(1);
        long conversationId = jdbc.queryForObject(
                "INSERT INTO conversations (user_id, character_id) VALUES (?, 1) RETURNING id", Long.class, userId);
        jdbc.update(
                "INSERT INTO chat_messages (conversation_id, connection_id, request_id, sender, content, reaction)"
                        + " VALUES (?, ?, ?, 'CHARACTER', '…왔냐.', 'GREETING')",
                conversationId,
                sessionId,
                UUID.randomUUID());

        SessionClosing closing = new SessionClosing(sessionId, userId, CHARACTER_ID, "채린", "NORMAL", 600);
        closingHandler.close(closing, closingHandler.draft(closing));

        verify(llm, never()).complete(eq(LlmPurpose.SUMMARY), any(), any(), any(), any());
        assertThat(jdbc.queryForObject(
                        "SELECT count(*) FROM conversation_recaps WHERE conversation_id = ?",
                        Integer.class,
                        conversationId))
                .isZero();
        assertThat(jdbc.queryForObject(
                        "SELECT count(*) FROM chat_messages WHERE conversation_id = ? AND recapped_at IS NULL",
                        Integer.class,
                        conversationId))
                .isZero();
    }

    @Test
    void earlierSilentConnectionStaysOutOfTheNextCard() throws Exception {
        // 취소(22 CANCELLED)처럼 종료 단계를 안 거친 앞 연결의 첫마디는 다음 연결 카드에 넣지 않고 표시만 한다
        when(relationQuery.stage(userId, CHARACTER_ID)).thenReturn(1);
        send(UUID.randomUUID(), "파이팅").andExpect(status().isOk());
        long conversationId = jdbc.queryForObject("SELECT id FROM conversations WHERE user_id = ?", Long.class, userId);
        long cancelled = jdbc.queryForObject(
                "INSERT INTO connections (user_id, character_id, ended_at, end_type)"
                        + " VALUES (?, 1, now(), 'CANCELLED') RETURNING id",
                Long.class,
                userId);
        long greeting = jdbc.queryForObject(
                "INSERT INTO chat_messages (conversation_id, connection_id, request_id, sender, content, reaction)"
                        + " VALUES (?, ?, ?, 'CHARACTER', '…왔냐.', 'GREETING') RETURNING id",
                Long.class,
                conversationId,
                cancelled,
                UUID.randomUUID());

        SessionClosing closing = new SessionClosing(sessionId, userId, CHARACTER_ID, "채린", "NORMAL", 600);
        DialogueService.ClosingDraft draft = (DialogueService.ClosingDraft) closingHandler.draft(closing);
        assertThat(draft.silentIds()).containsExactly(greeting);
        assertThat(draft.pendingIds()).doesNotContain(greeting).isNotEmpty();
        closingHandler.close(closing, draft);

        assertThat(jdbc.queryForObject(
                        "SELECT count(*) FROM chat_messages WHERE conversation_id = ? AND recapped_at IS NULL",
                        Integer.class,
                        conversationId))
                .isZero();
    }

    private void event(long eventId, String type) {
        when(sessionQuery.findEvent(sessionId, eventId))
                .thenReturn(Optional.of(new SessionEventInfo(eventId, sessionId, type, Instant.now())));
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
                .andExpect(jsonPath("$.data.messages[1].trigger").value(nullValue()))
                .andExpect(jsonPath("$.data.nextCursor").value(nullValue()));
        mvc.perform(get("/api/mates/{id}/messages", CHARACTER_ID)
                        .param("cursor", "abc")
                        .with(jwt().jwt(j -> j.subject(String.valueOf(userId)))))
                .andExpect(status().isBadRequest());
    }

    @Test
    void deleteHidesOneMessageFromRoomAndNextPrompt() throws Exception {
        // 55 메시지 지우기 (2026-12-01): 그 한 줄만 가림. 32 · 다음 답장의 이전 대화에서 빠짐, 이미 지운 것도 204
        UUID first = UUID.randomUUID();
        send(first, "비밀 얘기").andExpect(status().isOk());
        long said = jdbc.queryForObject(
                "SELECT id FROM chat_messages WHERE request_id = ? AND sender = 'USER'", Long.class, first);
        long other = jdbc.queryForObject(
                "INSERT INTO users (nickname, email, password) VALUES ('남', ?, 'x') RETURNING id",
                Long.class,
                UUID.randomUUID() + "@dialogue.test");

        deleteMessage(other, said).andExpect(status().isNotFound()); // 남의 대화방 메시지
        mvc.perform(delete("/api/mates/{id}/messages/{m}", 999, said)
                        .with(jwt().jwt(j -> j.subject(String.valueOf(userId)))))
                .andExpect(status().isNotFound()); // 다른 메이트
        deleteMessage(userId, said).andExpect(status().isNoContent());
        deleteMessage(userId, said).andExpect(status().isNoContent()); // 다시 불러도 같음

        mvc.perform(get("/api/mates/{id}/messages", CHARACTER_ID)
                        .with(jwt().jwt(j -> j.subject(String.valueOf(userId)))))
                .andExpect(jsonPath("$.data.messages.length()").value(1))
                .andExpect(jsonPath("$.data.messages[0].sender").value("MATE")); // 답장은 남음
        // 지우지 않고 가림: 다음 답장의 이전 대화 · 흐름 카드는 가린 줄을 뺀다 (promptLines, 신고 41과 같은 길)
        assertThat(jdbc.queryForObject(
                        "SELECT hidden_at IS NOT NULL FROM chat_messages WHERE id = ?", Boolean.class, said))
                .isTrue();
    }

    private ResultActions deleteMessage(long user, long messageId) throws Exception {
        return mvc.perform(delete("/api/mates/{id}/messages/{m}", CHARACTER_ID, messageId)
                .with(jwt().jwt(j -> j.subject(String.valueOf(user)))));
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
