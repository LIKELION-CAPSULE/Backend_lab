package com.capsule.dialogue;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.startsWith;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.capsule.TestcontainersConfiguration;
import com.capsule.dialogue.client.Decider;
import com.capsule.dialogue.client.LlmJson;
import com.jayway.jsonpath.JsonPath;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/** LLM 실험실 API를 Fake 공급자로 끝까지 돌려 본다. 실험실은 로그인 없이 열린다 (local·test에서만 켜짐) */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
class LabTest {

    static final String API = "/internal/llm-lab/api";

    @Autowired
    MockMvc mvc;

    @Autowired
    JdbcTemplate jdbc;

    @MockitoSpyBean // 호감도 테스트만 태도를 정해 준다. 나머지는 진짜(가짜 공급자) 결정 그대로
    Decider decider;

    @Test
    void pageAndMetaOpenWithoutLogin() throws Exception {
        mvc.perform(get("/internal/llm-lab"))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.TEXT_HTML));
        // 토큰을 안 넣었으면 이 컴퓨터에서 온 요청만 (MockMvc 기본 주소는 127.0.0.1)
        mvc.perform(get(API + "/meta").with(r -> {
                    r.setRemoteAddr("192.168.0.23");
                    return r;
                }))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("LAB_TOKEN_REQUIRED"));
        mvc.perform(get(API + "/meta"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.defaultProvider").value("fake"))
                .andExpect(jsonPath("$.characters[*].id").value(hasItem(1)))
                .andExpect(jsonPath("$.routes[?(@.purpose == 'CHAT')].models.anthropic")
                        .value(hasItem("claude-sonnet-5-5")))
                .andExpect(jsonPath("$.tokenRequired").value(false));
    }

    @Test
    void draftPromptCanBeTriedInLabThenActivated() throws Exception {
        mvc.perform(get(API + "/prompts").param("key", "mate.system"))
                .andExpect(jsonPath("$[0].status").value("ACTIVE"))
                .andExpect(jsonPath("$[0].note").value(startsWith("시드")));

        long draft = id(call(
                post(API + "/prompts"),
                Map.of(
                        "key",
                        "mate.system",
                        "characterId",
                        1,
                        "body",
                        "너는 {{speaker}}. 실험 버전",
                        "note",
                        "실험",
                        "activate",
                        false)));
        // 파이프라인은 SCENE 하나 (비우면 SCENE). SIMPLE은 모르는 이름
        call(post(API + "/sessions"), Map.of("title", "옛 파이프라인", "characterId", 1, "pipeline", "SIMPLE"))
                .andExpect(status().isBadRequest());
        long session = id(call(
                post(API + "/sessions"),
                Map.of(
                        "title",
                        "드래프트 시험",
                        "characterId",
                        1,
                        "config",
                        Map.of("nickname", "민수", "pinnedPrompts", Map.of("mate.system", draft)))));

        String turn = body(call(post(API + "/sessions/" + session + "/turns"), Map.of("text", "안녕"))
                .andExpect(status().isOk())
                // Fake 답의 앞은 마지막 메시지(상황 카드 + 이번 말)의 머리라 꼬리만 본다
                .andExpect(jsonPath("$.reply").value(org.hamcrest.Matchers.endsWith("… 그렇구나. 나도 그래.")))
                // 구조화 출력(ADR 0050): Fake는 표정 enum의 첫 값(채린 '삐짐'). 호감도는 정책 읽기의 태도: 가짜 결정 모델은 NEUTRAL → 0
                .andExpect(jsonPath("$.emotion").value("삐짐"))
                .andExpect(jsonPath("$.affinity").value(0))
                .andExpect(jsonPath("$.overBudget").value(false))
                .andExpect(jsonPath("$.trace.prompts['mate.system'].id").value(draft))
                .andExpect(jsonPath("$.usages[*].purpose").value(hasItem("CHAT"))) // v10: 정책 읽기(DECIDE)가 앞에 올 수 있다
                .andExpect(jsonPath("$.usages[?(@.purpose == 'CHAT')].request.system[0].text")
                        .value(contains("너는 채린. 실험 버전")))
                .andExpect(jsonPath("$.usages[?(@.purpose == 'CHAT')].request.system[0].cache")
                        .value(contains(true))));
        long turnId = ((Number) JsonPath.read(turn, "$.id")).longValue();
        call(patch(API + "/turns/" + turnId), Map.of("score", 5, "note", "좋음"))
                .andExpect(jsonPath("$.rating").value(5));

        // 두 번째 턴에는 앞 대화가 메시지로 들어간다
        call(post(API + "/sessions/" + session + "/turns"), Map.of("text", "수학 하는 중"))
                .andExpect(jsonPath("$.usages[?(@.purpose == 'CHAT')].request.messages.length()")
                        .value(contains(3)));

        // 켜면 이 캐릭터는 공통 시드보다 캐릭터 전용 버전을 쓴다
        call(post(API + "/prompts/" + draft + "/activate"), null)
                .andExpect(jsonPath("$.status").value("ACTIVE"));
        mvc.perform(get(API + "/prompts/active").param("characterId", "1"))
                .andExpect(jsonPath("$['mate.system'].id").value(draft))
                .andExpect(jsonPath("$['summary.system'].characterId").value(org.hamcrest.Matchers.nullValue()));

        call(post(API + "/sessions/" + session + "/reset"), null)
                .andExpect(jsonPath("$.turnCount").value(0));
    }

    @Test
    void playgroundRunsOneStepManyTimes() throws Exception {
        // 완료 대사(closing)는 LLM이 아니라 미리 쓴 대사라 실험실에 없다 (ADR 0051)
        call(post(API + "/playground"), Map.of("kind", "closing", "characterId", 1, "repeat", 3))
                .andExpect(status().isBadRequest());

        // 상태 반응에도 방금 나눈 대화가 들어간다 (서비스처럼 최근 몇 줄만)
        call(
                        post(API + "/playground"),
                        Map.of(
                                "kind",
                                "reaction",
                                "characterId",
                                1,
                                "trigger",
                                "AWAY",
                                "intensity",
                                3,
                                "repeat",
                                3,
                                "config",
                                Map.of("nickname", "민수"),
                                "history",
                                List.of(
                                        Map.of("sender", "USER", "content", "잠깐 물 좀 떠 올게"),
                                        Map.of("sender", "CHARACTER", "content", "그래, 다녀와."))))
                .andExpect(jsonPath("$.length()").value(3))
                .andExpect(jsonPath("$[0].output.content").value(startsWith("(가짜 반응)")))
                .andExpect(jsonPath("$[0].usages[0].purpose").value("REACTION"))
                // 캐릭터 설정이 있으면 답장과 같은 고정 블록 하나, 방금 나눈 대화는 메시지로, 상황 카드 + 일어난 일은 마지막 사용자 차례 (ADR 0047)
                .andExpect(jsonPath("$[0].usages[0].request.messages[0].text").value("잠깐 물 좀 떠 올게"))
                .andExpect(jsonPath("$[0].usages[0].request.messages[2].text")
                        .value(org.hamcrest.Matchers.allOf(
                                org.hamcrest.Matchers.containsString("<상황>"),
                                org.hamcrest.Matchers.containsString("상대: 민수"),
                                org.hamcrest.Matchers.containsString("5분째 돌아오지 않았다"),
                                org.hamcrest.Matchers.not(
                                        org.hamcrest.Matchers.containsString("말도 없이 가네"))))) // 말투 예시 없음
                .andExpect(jsonPath("$[0].usages[0].request.system.length()").value(1))
                // 고정 블록은 mate.system 그대로: 정체성 · 지금 장면 · 이 장면의 말투 · 규칙 · 답 형식 (답장과 같은 캐시)
                .andExpect(jsonPath("$[0].usages[0].request.system[0].text")
                        .value(org.hamcrest.Matchers.allOf(
                                org.hamcrest.Matchers.containsString("이름은 강채린"),
                                org.hamcrest.Matchers.containsString("# 지금 장면"),
                                org.hamcrest.Matchers.containsString("집에 바로 가기 싫어서"),
                                org.hamcrest.Matchers.not(
                                        org.hamcrest.Matchers.containsString("대하는 법")), // EP01은 tone이 없다 (v28)
                                org.hamcrest.Matchers.containsString(
                                        "네 얼굴과 목소리만 간다"), // 매체 사실 (v10, ADR 0057: 대화 예시는 뺌)
                                org.hamcrest.Matchers.containsString("# 답하는 형식"),
                                org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString("말도 없이 가네")))));

        mvc.perform(get(API + "/usages/summary").param("days", "1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[*].purpose").value(hasItem("REACTION")));
    }

    @Test
    void labTurnStoresAffinityDeltaFromThePolicyRead() throws Exception {
        // ADR 0058: 결정 모델이 태도를 COMPLIMENT(+2)로 읽으면 그 턴의 호감도 변화로 남는다. 방의 시작 호감도 위에서 0~100으로 잘린다 (99 → 100이라 +1)
        doAnswer(inv -> {
                    Map<String, ?> q = inv.getArgument(1);
                    return q.containsKey("attitude")
                            ? Map.of("attitude", new Decider.Decision("COMPLIMENT", 0.9))
                            : inv.callRealMethod();
                })
                .when(decider)
                .decide(anyString(), any(), any());
        long session = id(call(
                post(API + "/sessions"),
                Map.of("title", "호감도", "characterId", 1, "config", Map.of("relationLevel", 3, "affinity", 99))));
        call(post(API + "/sessions/" + session + "/turns"), Map.of("text", "오늘 설명 진짜 잘했어, 너 똑똑하다"))
                .andExpect(jsonPath("$.affinity").value(1))
                .andExpect(jsonPath("$.trace.signal").value("COMPLIMENT"))
                .andExpect(jsonPath("$.trace.stage").value(3));
        // 100에서 더 오르지 않는다
        call(post(API + "/sessions/" + session + "/turns"), Map.of("text", "역시 너 최고야, 진짜 똑똑하다"))
                .andExpect(jsonPath("$.affinity").value(0));
        mvc.perform(get(API + "/sessions/" + session))
                .andExpect(jsonPath("$.config.affinity").value(99))
                .andExpect(jsonPath("$.turns[*].affinity").value(contains(1, 0)));
    }

    @Test
    void testerAccountPicksAnyUnlockedEpisode() throws Exception {
        // 50 · 51과 같은 규칙: 열린 장면이면 언제든 고른다, 잠긴 장면만 409 (2026-12-03. 옛: 다 열린 뒤에만)
        long userId = jdbc.queryForObject(
                "INSERT INTO users (nickname, email, password) VALUES ('장면', ?, 'x') RETURNING id",
                Long.class,
                "episode-" + UUID.randomUUID() + "@test.invalid");
        String q = "?userId=" + userId + "&mateId=1";
        mvc.perform(get(API + "/episodes" + q))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.selectable").value(true))
                .andExpect(jsonPath("$.current").value("EP01"));
        mvc.perform(put(API + "/episodes" + q + "&code=EP03"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("EPISODE_LOCKED"));

        call(put("/internal/llm-lab/api/relations?userId=" + userId + "&characterId=1"), Map.of("intimacyStage", 3))
                .andExpect(status().isOk());
        mvc.perform(put(API + "/episodes" + q + "&code=EP02"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.current").value("EP02")); // 3단계에서 EP02를 고름 (옛 규칙이면 409)
        mvc.perform(get(API + "/episodes" + q))
                .andExpect(jsonPath("$.selectable").value(true))
                .andExpect(jsonPath("$.stage").value(3))
                .andExpect(jsonPath("$.current").value("EP02"));
    }

    @Test
    void evalRunFinishesWithJudgeAndHumanScores() throws Exception {
        long caseId = id(call(
                post(API + "/eval/cases"),
                Map.of(
                        "name",
                        "짧은 대화",
                        "characterId",
                        1,
                        "turns",
                        List.of("안녕", "오늘 수학 해"),
                        "context",
                        Map.of("nickname", "민수"),
                        "rubric",
                        "짧게 답한다")));
        long runId = id(call(
                post(API + "/eval/runs"),
                // 기본 파이프라인(SCENE)으로: 처음엔 DB CHECK가 SIMPLE · ENGINE만 받아서 500이 났다
                Map.of("label", "기본", "caseIds", List.of(caseId), "repeats", 2, "pipeline", "SCENE", "judge", true)));

        String run = null;
        for (int i = 0; i < 100; i++) {
            run = body(mvc.perform(get(API + "/eval/runs/" + runId)));
            if (!"RUNNING".equals(JsonPath.read(run, "$.status"))) break;
            Thread.sleep(100);
        }
        assertThat((String) JsonPath.read(run, "$.status")).isEqualTo("DONE");
        assertThat((Integer) JsonPath.read(run, "$.done")).isEqualTo(2);
        assertThat((Integer) JsonPath.read(run, "$.errors")).isZero();
        assertThat((Double) JsonPath.read(run, "$.avgJudge")).isEqualTo(7.0);
        assertThat((String) JsonPath.read(run, "$.results[0].caseName")).isEqualTo("짧은 대화");
        // 대본 맨 앞에 16 첫마디(채린 GREETING 미리 쓴 대사, ADR 0054) + 대본 두 턴
        assertThat((List<?>) JsonPath.read(run, "$.results[0].transcript")).hasSize(3);
        assertThat((String) JsonPath.read(run, "$.results[0].transcript[0].user"))
                .isEqualTo("@GREETING");
        assertThat((String) JsonPath.read(run, "$.results[0].transcript[0].reply"))
                .isNotBlank();

        long resultId = ((Number) JsonPath.read(run, "$.results[0].id")).longValue();
        call(patch(API + "/eval/results/" + resultId), Map.of("score", 4))
                .andExpect(jsonPath("$.humanScore").value(4));
        mvc.perform(get(API + "/eval/runs/" + runId))
                .andExpect(jsonPath("$.avgHuman").value(4.0));
    }

    private ResultActions call(MockHttpServletRequestBuilder request, Object body) throws Exception {
        if (body != null) request.contentType(MediaType.APPLICATION_JSON).content(LlmJson.write(body));
        return mvc.perform(request);
    }

    private static long id(ResultActions result) throws Exception {
        return ((Number) JsonPath.read(body(result.andExpect(status().isOk())), "$.id")).longValue();
    }

    private static String body(ResultActions result) throws Exception {
        return result.andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
    }
}
