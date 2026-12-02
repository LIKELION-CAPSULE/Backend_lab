package com.capsule.relation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.capsule.TestcontainersConfiguration;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

/** 실험실 테스트 계정 탭의 호감도 · 친밀도 맞추기 (실험실 내부 API) */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
class RelationLabTest {

    static final long CHARACTER = 1;

    @Autowired
    MockMvc mvc;

    @Autowired
    JdbcTemplate jdbc;

    @Test
    void adjustKeepsLedgerAndReportConsistent() throws Exception {
        long userId = jdbc.queryForObject(
                "INSERT INTO users (nickname, email, password) VALUES ('흐름', ?, 'x') RETURNING id",
                Long.class,
                "flow-" + UUID.randomUUID() + "@test.invalid");
        long sessionId = jdbc.queryForObject(
                "INSERT INTO connections (user_id, character_id) VALUES (?, 1) RETURNING id", Long.class, userId);

        adjust(userId, "{\"points\": 80, \"sessionId\": " + sessionId + "}")
                .andExpect(jsonPath("$.relation.points").value(80))
                .andExpect(jsonPath("$.relation.stage").value(3))
                .andExpect(jsonPath("$.logs[0].reason").value("ADJUST"))
                .andExpect(jsonPath("$.logs[0].delta").value(30));
        // 0~100 밖은 잘리고, 잘린 만큼만 기록된다
        adjust(userId, "{\"points\": 150, \"sessionId\": " + sessionId + "}")
                .andExpect(jsonPath("$.relation.points").value(100))
                .andExpect(jsonPath("$.logs[0].delta").value(20));
        // 테스트 계정 탭은 연결 없이 맞춘다: 기록의 연결 id만 비어 있다 (relation_logs.connection_id는 null 허용)
        adjust(userId, "{\"points\": 60}")
                .andExpect(jsonPath("$.relation.points").value(60))
                .andExpect(jsonPath("$.logs[0].delta").value(-40))
                .andExpect(jsonPath("$.logs[0].sessionId").doesNotExist());

        // 50 + 기록의 합 = 지금 점수
        int logSum = jdbc.queryForObject(
                "SELECT sum(delta) FROM relation_logs l JOIN user_character_relations r ON r.id = l.relation_id"
                        + " WHERE r.user_id = ?",
                Integer.class,
                userId);
        assertThat(50 + logSum).isEqualTo(60);

        mvc.perform(get("/internal/llm-lab/api/relations")
                        .param("userId", String.valueOf(userId))
                        .param("characterId", String.valueOf(CHARACTER)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.logs.length()").value(3));
    }

    @Test
    void intimacyStageJumpsBothWaysForEpisodeTesting() throws Exception {
        // 5단계는 누적 40시간 (하루 2시간 한도라 20일): 에피소드 해금 테스트용으로 바로 맞춘다. 연결 없이도 된다
        long userId = jdbc.queryForObject(
                "INSERT INTO users (nickname, email, password) VALUES ('단계', ?, 'x') RETURNING id",
                Long.class,
                "stage-" + UUID.randomUUID() + "@test.invalid");

        adjust(userId, "{\"intimacyStage\": 5}")
                .andExpect(jsonPath("$.intimacyStage").value(5));
        assertThat(jdbc.queryForObject(
                        "SELECT credited_seconds FROM user_character_relations WHERE user_id = ?",
                        Integer.class,
                        userId))
                .isEqualTo(144_000);
        adjust(userId, "{\"intimacyStage\": 2}")
                .andExpect(jsonPath("$.intimacyStage").value(2));
        // 테스트 계정 탭의 최근 연결 목록: 운영자가 userId를 몰라도 고른다 (닉네임 · 저장된 단계)
        jdbc.update(
                "UPDATE user_character_relations SET last_met_at = now() + interval '1 day' WHERE user_id = ?", userId);
        mvc.perform(get("/internal/llm-lab/api/relations/recent"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].userId").value(userId))
                .andExpect(jsonPath("$[0].nickname").value("단계"))
                .andExpect(jsonPath("$[0].intimacyStage").value(2));
        mvc.perform(put("/internal/llm-lab/api/relations")
                        .param("userId", String.valueOf(userId))
                        .param("characterId", String.valueOf(CHARACTER))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"intimacyStage\": 6}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void adjustOnlyFromThisComputer() throws Exception {
        // 실험실 보안 체인이 이 경로도 맡는다: 토큰이 없으면 이 컴퓨터(loopback)에서 온 요청만
        mvc.perform(put("/internal/llm-lab/api/relations")
                        .param("userId", "1")
                        .param("characterId", String.valueOf(CHARACTER))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"points\": 100}")
                        .with(r -> {
                            r.setRemoteAddr("192.168.0.23");
                            return r;
                        }))
                .andExpect(status().isUnauthorized());
    }

    private ResultActions adjust(long userId, String body) throws Exception {
        return mvc.perform(put("/internal/llm-lab/api/relations")
                        .param("userId", String.valueOf(userId))
                        .param("characterId", String.valueOf(CHARACTER))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isOk());
    }
}
