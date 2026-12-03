package com.capsule.session;

import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.nullValue;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.capsule.TestcontainersConfiguration;
import com.capsule.content.api.AvatarQuery;
import com.capsule.content.api.CharacterQuery;
import com.capsule.content.api.ContentTypes.MateInfo;
import com.capsule.content.api.ContentTypes.UnlockInfo;
import com.capsule.content.api.MateQuery;
import com.capsule.content.api.ReactionQuery;
import com.capsule.content.api.UnlockQuery;
import com.capsule.relation.api.RelationCommands;
import com.capsule.relation.api.RelationQuery;
import com.capsule.relation.api.RelationTypes.IntimacyNow;
import com.capsule.session.api.SessionClosingHandler;
import com.capsule.user.api.UserQuery;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

/**
 * 내 메이트 (api.md 37) · 내 기록 (api.md 38) 통합 테스트. 연결 행은 실제 DB(캐릭터 1 · 2 시드), 다른 모듈 api는 목.
 * 목 구성은 SessionApiTest와 같게 둬서 스프링 컨텍스트를 같이 쓴다
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
class RecordApiTest {

    static final List<String> STAGES = List.of("처음 본 사이", "아는 사이", "친구", "단짝", "특별한 사이");
    static final MateInfo MATE1 = mate(1, "채린");
    static final MateInfo MATE2 = mate(2, "도윤");
    static final UnlockInfo SHY = new UnlockInfo(9, "EXPRESSION", "수줍은 웃음", 2, "shy", null);
    static final UnlockInfo NIGHT =
            new UnlockInfo(10, "VOICE_LINE", "잘 자", 3, null, "https://cdn.capsule.invalid/chaerin/night.mp3");

    @Autowired
    MockMvc mvc;

    @Autowired
    JdbcTemplate jdbc;

    @MockitoBean
    UserQuery userQuery;

    @MockitoBean
    AvatarQuery avatarQuery;

    @MockitoBean
    MateQuery mateQuery;

    @MockitoBean
    CharacterQuery characterQuery;

    @MockitoBean
    ReactionQuery reactionQuery;

    @MockitoBean
    RelationQuery relationQuery;

    @MockitoBean
    RelationCommands relationCommands;

    @MockitoBean
    UnlockQuery unlockQuery;

    @MockitoBean
    SessionClosingHandler closingHandler;

    long userId;

    @BeforeEach
    void setUp() {
        userId = newUser();
        given(mateQuery.find(1L)).willReturn(Optional.of(MATE1));
        given(mateQuery.find(2L)).willReturn(Optional.of(MATE2));
        given(relationQuery.stage(anyLong(), eq(1L))).willReturn(2);
        given(relationQuery.stage(anyLong(), eq(2L))).willReturn(4);
        given(relationQuery.intimacyNow(anyLong(), eq(1L))).willReturn(new IntimacyNow(2, 4000, 14000, 2));
        given(relationQuery.intimacyNow(anyLong(), eq(2L))).willReturn(new IntimacyNow(5, 150000, null, 100));
        given(relationQuery.unlockedContentIds(anyLong())).willReturn(Set.of(9L));
        given(unlockQuery.between(1L, 0, Integer.MAX_VALUE)).willReturn(List.of(SHY, NIGHT));
        given(unlockQuery.between(2L, 0, Integer.MAX_VALUE)).willReturn(List.of());
    }

    // ---- 37 내 메이트

    @Test
    void myMatesEmptyWithoutEndedConnections() throws Exception {
        // 진행 중 연결만 있으면 아직 내 메이트가 아니다
        jdbc.update("INSERT INTO connections (user_id, character_id, started_at) VALUES (?, 1, now())", userId);
        myMates().andExpect(status().isOk()).andExpect(jsonPath("$.data.mates", hasSize(0)));
    }

    @Test
    void myMatesSumsEndedConnectionsLatestFirst() throws Exception {
        connection(1, "2026-11-02T10:00:00Z", 3600, 3000);
        long latest1 = connection(1, "2026-11-05T10:00:00Z", 1200, 1000);
        for (int h = 0; h < 6; h++) {
            connection(2, "2026-11-06T0" + h + ":00:00Z", 600, 500);
        }
        jdbc.update("INSERT INTO connections (user_id, character_id, started_at) VALUES (?, 1, now())", userId);
        connectionOf(newUser(), 1, "2026-11-07T10:00:00Z", 9999, 9999); // 남의 연결
        cancelled(1, "2026-11-08T10:00:00Z"); // 취소한 연결은 어디에도 안 잡힌다 (22 '취소')

        myMates()
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.mates", hasSize(2)))
                // 마지막 연결이 최근인 메이트(2)부터
                .andExpect(jsonPath("$.data.mates[0].id").value(2))
                .andExpect(jsonPath("$.data.mates[0].connectionCount").value(6))
                .andExpect(jsonPath("$.data.mates[0].totalPresentSeconds").value(3000))
                .andExpect(jsonPath("$.data.mates[0].totalConnectedSeconds").value(3600))
                .andExpect(jsonPath("$.data.mates[0].relation.stage").value(5))
                .andExpect(jsonPath("$.data.mates[0].relation.stageName").value("특별한 사이"))
                .andExpect(jsonPath("$.data.mates[0].relation.nextStageName").value(nullValue()))
                .andExpect(jsonPath("$.data.mates[0].relation.nextStageSeconds").value(nullValue()))
                .andExpect(jsonPath("$.data.mates[0].unlocks", hasSize(0)))
                .andExpect(jsonPath("$.data.mates[0].recent", hasSize(5)))
                .andExpect(jsonPath("$.data.mates[1].id").value(1))
                .andExpect(jsonPath("$.data.mates[1].name").value("채린"))
                .andExpect(jsonPath("$.data.mates[1].cardImageUrl").value(MATE1.cardImageUrl()))
                .andExpect(jsonPath("$.data.mates[1].firstMetAt").value("2026-11-02T10:00:00Z"))
                .andExpect(jsonPath("$.data.mates[1].lastConnectedAt").value("2026-11-05T10:00:00Z"))
                .andExpect(jsonPath("$.data.mates[1].connectionCount").value(2))
                .andExpect(jsonPath("$.data.mates[1].totalPresentSeconds").value(4000))
                .andExpect(jsonPath("$.data.mates[1].totalConnectedSeconds").value(4800))
                .andExpect(jsonPath("$.data.mates[1].relation.stage").value(2))
                .andExpect(jsonPath("$.data.mates[1].relation.stageName").value("아는 사이"))
                .andExpect(jsonPath("$.data.mates[1].relation.nextStageName").value("친구"))
                .andExpect(jsonPath("$.data.mates[1].relation.nextStageSeconds").value(14000))
                .andExpect(jsonPath("$.data.mates[1].relation.stageProgress").value(2))
                .andExpect(jsonPath("$.data.mates[1].unlocks[*].id", contains(9, 10)))
                .andExpect(jsonPath("$.data.mates[1].unlocks[0].unlocked").value(true))
                .andExpect(
                        jsonPath("$.data.mates[1].unlocks[0].unlockStageName").value("아는 사이"))
                .andExpect(jsonPath("$.data.mates[1].unlocks[0].expressionName").value("shy"))
                .andExpect(jsonPath("$.data.mates[1].unlocks[1].unlocked").value(false))
                .andExpect(jsonPath("$.data.mates[1].unlocks[1].type").value("VOICE_LINE"))
                .andExpect(
                        jsonPath("$.data.mates[1].unlocks[1].unlockStageName").value("친구"))
                .andExpect(jsonPath("$.data.mates[1].unlocks[1].assetUrl").value(NIGHT.assetUrl()))
                .andExpect(jsonPath("$.data.mates[1].recent", hasSize(2)))
                .andExpect(jsonPath("$.data.mates[1].recent[0].connectionId").value(latest1))
                .andExpect(jsonPath("$.data.mates[1].recent[0].startedAt").value("2026-11-05T10:00:00Z"))
                .andExpect(jsonPath("$.data.mates[1].recent[0].endedAt").value("2026-11-05T11:00:00Z"))
                .andExpect(jsonPath("$.data.mates[1].recent[0].presentSeconds").value(1000))
                .andExpect(
                        jsonPath("$.data.mates[1].recent[0].connectedSeconds").value(1200));
    }

    // ---- 38 내 기록

    @Test
    void recordsEmptyStillHasZeroBuckets() throws Exception {
        records("range=WEEK&date=2026-11-04")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.from").value("2026-11-02"))
                .andExpect(jsonPath("$.data.to").value("2026-11-08"))
                .andExpect(jsonPath("$.data.totalPresentSeconds").value(0))
                .andExpect(jsonPath("$.data.totalConnectedSeconds").value(0))
                .andExpect(jsonPath("$.data.connectedDays").value(0))
                .andExpect(jsonPath("$.data.connectionCount").value(0))
                .andExpect(jsonPath("$.data.buckets", hasSize(7)))
                .andExpect(jsonPath("$.data.buckets[0].key").value("2026-11-02"))
                .andExpect(jsonPath("$.data.buckets[0].presentSeconds").value(0))
                .andExpect(jsonPath("$.data.buckets[6].key").value("2026-11-08"))
                .andExpect(jsonPath("$.data.mates", hasSize(0)))
                .andExpect(jsonPath("$.data.recent", hasSize(0)));
        // 기준 날짜가 없으면 오늘
        records("range=MONTH")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.buckets").isArray());
    }

    @Test
    void weekCountsConnectionsOnTheDayTheyStartedFromMidnight() throws Exception {
        // 하루는 0시(KST) = 15:00Z에 바뀐다 (api.md 16, 2026-12-01 오전 5시 → 0시)
        // KST 11/1(일) 23:59 → 이 주에서 빠짐
        connection(1, "2026-11-01T14:59:00Z", 100, 100);
        // KST 11/2(월) 00:00 → 11/2
        long monday = connection(1, "2026-11-01T15:00:00Z", 1000, 800);
        // KST 11/3(화) 23:00 → 11/3
        connection(1, "2026-11-03T14:00:00Z", 2000, 1500);
        // KST 11/8(일) 23:59 → 11/8. 다음 날 끝나도 시작한 날에 센다
        long sunday = connection(1, "2026-11-08T14:59:00Z", 3000, 2500);
        // KST 11/9(월) 00:00 → 다음 주
        connection(1, "2026-11-08T15:00:00Z", 100, 100);
        // 진행 중 연결은 빠짐
        jdbc.update(
                "INSERT INTO connections (user_id, character_id, started_at) VALUES (?, 1, '2026-11-04T10:00:00Z')",
                userId);
        connectionOf(newUser(), 1, "2026-11-04T10:00:00Z", 9999, 9999); // 남의 연결
        cancelled(1, "2026-11-05T10:00:00Z"); // 취소한 연결은 연결 수 · 연결한 날 · recent에서 빠짐 (22 '취소')

        records("range=WEEK&date=2026-11-04")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.from").value("2026-11-02"))
                .andExpect(jsonPath("$.data.to").value("2026-11-08"))
                .andExpect(jsonPath("$.data.totalConnectedSeconds").value(6000))
                .andExpect(jsonPath("$.data.totalPresentSeconds").value(4800))
                .andExpect(jsonPath("$.data.connectedDays").value(3))
                .andExpect(jsonPath("$.data.connectionCount").value(3))
                .andExpect(jsonPath("$.data.buckets", hasSize(7)))
                .andExpect(jsonPath("$.data.buckets[0].key").value("2026-11-02"))
                .andExpect(jsonPath("$.data.buckets[0].connectedSeconds").value(1000))
                .andExpect(jsonPath("$.data.buckets[0].presentSeconds").value(800))
                .andExpect(jsonPath("$.data.buckets[0].connectionCount").value(1))
                .andExpect(jsonPath("$.data.buckets[1].connectedSeconds").value(2000))
                .andExpect(jsonPath("$.data.buckets[2].connectedSeconds").value(0))
                .andExpect(jsonPath("$.data.buckets[2].connectionCount").value(0))
                .andExpect(jsonPath("$.data.buckets[3].connectionCount").value(0)) // 취소한 연결은 횟수에도 안 셈
                .andExpect(jsonPath("$.data.buckets[6].key").value("2026-11-08"))
                .andExpect(jsonPath("$.data.buckets[6].connectedSeconds").value(3000))
                .andExpect(jsonPath("$.data.mates", hasSize(1)))
                .andExpect(jsonPath("$.data.mates[0].mateId").value(1))
                .andExpect(jsonPath("$.data.mates[0].name").value("채린"))
                .andExpect(jsonPath("$.data.mates[0].connectionCount").value(3))
                .andExpect(jsonPath("$.data.mates[0].presentSeconds").value(4800))
                .andExpect(jsonPath("$.data.mates[0].connectedSeconds").value(6000))
                .andExpect(jsonPath("$.data.mates[0].stage").value(2))
                // 최근 끝난 순
                .andExpect(jsonPath("$.data.recent", hasSize(3)))
                .andExpect(jsonPath("$.data.recent[0].connectionId").value(sunday))
                .andExpect(jsonPath("$.data.recent[0].startedAt").value("2026-11-08T14:59:00Z"))
                .andExpect(jsonPath("$.data.recent[0].mateName").value("채린"))
                .andExpect(jsonPath("$.data.recent[2].connectionId").value(monday));
        // 주의 아무 날이나 기준으로 줘도 같은 주 (일요일 기준 → 그 주 월요일부터)
        records("range=WEEK&date=2026-11-08")
                .andExpect(jsonPath("$.data.from").value("2026-11-02"))
                .andExpect(jsonPath("$.data.connectionCount").value(3));
    }

    @Test
    void dayReturnsEveryConnectionOfThatDay() throws Exception {
        for (int i = 0; i < 7; i++) { // KST 11/4 00:00부터 1시간마다 7번 (하루는 0시에 바뀜)
            connection(
                    1,
                    java.time.Instant.parse("2026-11-03T15:00:00Z")
                            .plusSeconds(3600L * i)
                            .toString(),
                    60,
                    60);
        }
        connection(1, "2026-11-03T14:59:00Z", 60, 60); // KST 11/3 23:59 → 전날
        connection(1, "2026-11-04T15:00:00Z", 60, 60); // KST 11/5 00:00 → 다음 날

        records("range=DAY&date=2026-11-04")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.from").value("2026-11-04"))
                .andExpect(jsonPath("$.data.to").value("2026-11-04"))
                .andExpect(jsonPath("$.data.connectionCount").value(7))
                .andExpect(jsonPath("$.data.buckets", hasSize(1)))
                .andExpect(jsonPath("$.data.buckets[0].connectionCount").value(7))
                .andExpect(jsonPath("$.data.recent", hasSize(7))); // 5개 제한 없음
        records("range=WEEK&date=2026-11-04")
                .andExpect(jsonPath("$.data.buckets[2].connectionCount").value(7))
                .andExpect(jsonPath("$.data.recent", hasSize(5)));
    }

    @Test
    void monthAndYearBuckets() throws Exception {
        connection(1, "2026-10-31T14:59:00Z", 100, 100); // KST 10/31 23:59 → 10/31
        connection(1, "2026-10-31T15:00:00Z", 200, 200); // KST 11/1 00:00 → 11/1
        connection(1, "2026-11-30T14:59:00Z", 300, 300); // KST 11/30 23:59 → 11/30
        connection(1, "2026-12-31T14:59:00Z", 400, 400); // KST 12/31 23:59 → 12/31
        connection(1, "2026-12-31T15:00:00Z", 500, 500); // KST 2027/1/1 00:00 → 내년

        records("range=MONTH&date=2026-11-15")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.from").value("2026-11-01"))
                .andExpect(jsonPath("$.data.to").value("2026-11-30"))
                .andExpect(jsonPath("$.data.buckets", hasSize(30)))
                .andExpect(jsonPath("$.data.buckets[0].key").value("2026-11-01"))
                .andExpect(jsonPath("$.data.buckets[0].connectedSeconds").value(200))
                .andExpect(jsonPath("$.data.buckets[29].key").value("2026-11-30"))
                .andExpect(jsonPath("$.data.buckets[29].connectedSeconds").value(300))
                .andExpect(jsonPath("$.data.connectionCount").value(2))
                .andExpect(jsonPath("$.data.connectedDays").value(2));

        records("range=YEAR&date=2026-11-15")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.from").value("2026-01-01"))
                .andExpect(jsonPath("$.data.to").value("2026-12-31"))
                .andExpect(jsonPath("$.data.buckets", hasSize(12)))
                .andExpect(jsonPath("$.data.buckets[0].key").value("2026-01"))
                .andExpect(jsonPath("$.data.buckets[0].connectedSeconds").value(0))
                .andExpect(jsonPath("$.data.buckets[9].key").value("2026-10"))
                .andExpect(jsonPath("$.data.buckets[9].connectedSeconds").value(100))
                .andExpect(jsonPath("$.data.buckets[10].key").value("2026-11"))
                .andExpect(jsonPath("$.data.buckets[10].connectedSeconds").value(500))
                .andExpect(jsonPath("$.data.buckets[11].key").value("2026-12"))
                .andExpect(jsonPath("$.data.buckets[11].connectedSeconds").value(400))
                .andExpect(jsonPath("$.data.totalConnectedSeconds").value(1000))
                .andExpect(jsonPath("$.data.connectionCount").value(4))
                .andExpect(jsonPath("$.data.connectedDays").value(4));
    }

    @Test
    void mateIdFiltersAndMatesSortByPresentTime() throws Exception {
        connection(1, "2026-11-03T10:00:00Z", 1000, 500);
        connection(2, "2026-11-04T10:00:00Z", 3000, 2000);
        connection(2, "2026-11-04T12:00:00Z", 1000, 1000);

        records("range=WEEK&date=2026-11-04")
                .andExpect(jsonPath("$.data.connectionCount").value(3))
                .andExpect(jsonPath("$.data.connectedDays").value(2))
                .andExpect(jsonPath("$.data.mates[*].mateId", contains(2, 1)))
                .andExpect(jsonPath("$.data.mates[0].stage").value(4))
                .andExpect(jsonPath("$.data.mates[0].connectionCount").value(2))
                .andExpect(jsonPath("$.data.recent[0].mateName").value("도윤"));

        records("range=WEEK&date=2026-11-04&mateId=1")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.connectionCount").value(1))
                .andExpect(jsonPath("$.data.totalConnectedSeconds").value(1000))
                .andExpect(jsonPath("$.data.mates", hasSize(1)))
                .andExpect(jsonPath("$.data.mates[0].mateId").value(1))
                .andExpect(jsonPath("$.data.recent", hasSize(1)))
                .andExpect(jsonPath("$.data.buckets[2].connectedSeconds").value(0));
    }

    @Test
    void zeroSecondConnectionsAreLeftOut() throws Exception {
        connection(1, "2026-11-04T03:00:00Z", 600, 500); // KST 11/4 12:00
        connection(1, "2026-11-04T04:00:00Z", 0, 0); // 연결하자마자 끊음
        connection(1, "2026-11-05T03:00:00Z", 0, 0); // 그날은 0초 연결뿐

        records("range=WEEK&date=2026-11-04")
                .andExpect(jsonPath("$.data.connectionCount").value(1))
                .andExpect(jsonPath("$.data.connectedDays").value(1))
                .andExpect(jsonPath("$.data.buckets[2].connectionCount").value(1))
                .andExpect(jsonPath("$.data.buckets[3].connectionCount").value(0))
                .andExpect(jsonPath("$.data.mates[0].connectionCount").value(1))
                .andExpect(jsonPath("$.data.recent", hasSize(1)));
    }

    @Test
    void requiresLogin() throws Exception {
        mvc.perform(get("/api/mates/me")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/records?range=WEEK")).andExpect(status().isUnauthorized());
    }

    @Test
    void recordsRejectsMissingOrInvalidQuery() throws Exception {
        for (String q : List.of("", "range=HOUR", "range=week", "range=WEEK&date=2026-13-01", "range=WEEK&mateId=x")) {
            records(q)
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
        }
    }

    // ---- 도우미

    static MateInfo mate(long id, String name) {
        return new MateInfo(
                id,
                name,
                null,
                "ALL",
                List.of(),
                null,
                "https://cdn.capsule.invalid/" + id + "/card.png",
                null,
                null,
                null,
                null,
                null,
                STAGES,
                false,
                true);
    }

    long newUser() {
        return jdbc.queryForObject("INSERT INTO users (nickname) VALUES ('기록테스트') RETURNING id", Long.class);
    }

    /** 전화 받기 연출 중 취소한 연결 (0초, end_type CANCELLED) */
    long cancelled(long mateId, String startedAt) {
        long id = connection(mateId, startedAt, 0, 0);
        jdbc.update("UPDATE connections SET end_type = 'CANCELLED', ended_at = started_at WHERE id = ?", id);
        return id;
    }

    /** 끝난 연결 하나. 1시간 뒤에 끝남 */
    long connection(long mateId, String startedAt, int connected, int present) {
        return connectionOf(userId, mateId, startedAt, connected, present);
    }

    long connectionOf(long user, long mateId, String startedAt, int connected, int present) {
        Instant start = Instant.parse(startedAt);
        return jdbc.queryForObject(
                "INSERT INTO connections (user_id, character_id, started_at, ended_at, end_type,"
                        + " connected_seconds, present_seconds, camera_on_seconds)"
                        + " VALUES (?, ?, ?, ?, 'NORMAL', ?, ?, ?) RETURNING id",
                Long.class,
                user,
                mateId,
                Timestamp.from(start),
                Timestamp.from(start.plusSeconds(3600)),
                connected,
                present,
                connected);
    }

    ResultActions myMates() throws Exception {
        return mvc.perform(get("/api/mates/me").with(jwt().jwt(j -> j.subject(String.valueOf(userId)))));
    }

    ResultActions records(String query) throws Exception {
        return mvc.perform(get("/api/records?" + query).with(jwt().jwt(j -> j.subject(String.valueOf(userId)))));
    }

    ResultActions connections(String query) throws Exception {
        return mvc.perform(get("/api/connections?" + query).with(jwt().jwt(j -> j.subject(String.valueOf(userId)))));
    }

    // ---- 짧은 연결 (api.md 37 '짧은 연결'): 60초 미만은 횟수 · 함께한 날 · 목록 · 시간 합계에서 모두 빠진다 (2026-12-01)

    @Test
    void shortConnectionsAreLeftOutOfEveryValue() throws Exception {
        connection(1, "2026-11-04T10:00:00Z", 1200, 1000); // 11/4 셈
        connection(1, "2026-11-04T11:00:00Z", 0, 0); // 바로 끊은 0초: 안 셈
        connection(1, "2026-11-05T10:00:00Z", 59, 50); // 11/5엔 짧은 연결뿐 → 함께한 날 아님
        long sixty = connection(1, "2026-11-06T10:00:00Z", 60, 60); // 60초는 셈 (경계)
        connection(1, "2026-11-07T10:00:00Z", 30, 30); // 가장 최근이지만 짧아서 recent 자리를 차지하지 않음

        records("range=WEEK&date=2026-11-04")
                .andExpect(jsonPath("$.data.connectionCount").value(2))
                .andExpect(jsonPath("$.data.connectedDays").value(2))
                .andExpect(jsonPath("$.data.totalConnectedSeconds").value(1260)) // 54 목록 합 (1200 + 60)
                .andExpect(jsonPath("$.data.totalPresentSeconds").value(1060))
                .andExpect(jsonPath("$.data.buckets[2].connectionCount").value(1))
                .andExpect(jsonPath("$.data.buckets[2].connectedSeconds").value(1200))
                .andExpect(jsonPath("$.data.buckets[3].connectionCount").value(0))
                .andExpect(jsonPath("$.data.buckets[3].connectedSeconds").value(0))
                .andExpect(jsonPath("$.data.mates[0].connectedSeconds").value(1260))
                .andExpect(jsonPath("$.data.mates[0].connectionCount").value(2))
                .andExpect(jsonPath("$.data.recent", hasSize(2)))
                .andExpect(jsonPath("$.data.recent[0].connectionId").value(sixty));
        records("range=DAY&date=2026-11-05")
                .andExpect(jsonPath("$.data.connectionCount").value(0))
                .andExpect(jsonPath("$.data.recent", hasSize(0)));

        myMates()
                .andExpect(jsonPath("$.data.mates[0].connectionCount").value(2))
                .andExpect(jsonPath("$.data.mates[0].totalConnectedSeconds").value(1260))
                .andExpect(jsonPath("$.data.mates[0].totalPresentSeconds").value(1060))
                .andExpect(jsonPath("$.data.mates[0].recent", hasSize(2)))
                .andExpect(jsonPath("$.data.mates[0].recent[0].connectionId").value(sixty));
    }

    /** 짧은 연결만 있는 메이트도 37 목록에는 나온다 (횟수 · 시간 0) */
    @Test
    void mateWithOnlyShortConnectionsStaysWithZeroCount() throws Exception {
        connection(2, "2026-11-04T10:00:00Z", 10, 10);
        myMates()
                .andExpect(jsonPath("$.data.mates", hasSize(1)))
                .andExpect(jsonPath("$.data.mates[0].connectionCount").value(0))
                .andExpect(jsonPath("$.data.mates[0].totalConnectedSeconds").value(0))
                .andExpect(jsonPath("$.data.mates[0].totalPresentSeconds").value(0))
                .andExpect(jsonPath("$.data.mates[0].recent", hasSize(0)));
    }

    // ---- 54 끝난 연결 목록

    @Test
    void connectionListPagesNewestStartFirst() throws Exception {
        long a = connection(1, "2026-11-01T10:00:00Z", 600, 500);
        long b = connection(2, "2026-11-02T10:00:00Z", 600, 500);
        long c = connection(1, "2026-11-03T10:00:00Z", 600, 500);
        long d = connection(1, "2026-11-04T10:00:00Z", 600, 500);
        long e = connection(2, "2026-11-05T10:00:00Z", 900, 800);
        connection(1, "2026-11-06T10:00:00Z", 59, 59); // 짧은 연결: 빠짐
        cancelled(1, "2026-11-07T10:00:00Z"); // 취소: 빠짐
        jdbc.update("INSERT INTO connections (user_id, character_id, started_at) VALUES (?, 1, now())", userId);
        connectionOf(newUser(), 1, "2026-11-08T10:00:00Z", 9999, 9999); // 남의 연결

        String first = read(connections("size=2")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.connections[*].connectionId", contains((int) e, (int) d)))
                .andExpect(jsonPath("$.data.connections[0].mateId").value(2))
                .andExpect(jsonPath("$.data.connections[0].mateName").value("도윤"))
                .andExpect(jsonPath("$.data.connections[0].startedAt").value("2026-11-05T10:00:00Z"))
                .andExpect(jsonPath("$.data.connections[0].endedAt").value("2026-11-05T11:00:00Z"))
                .andExpect(jsonPath("$.data.connections[0].connectedSeconds").value(900))
                .andExpect(jsonPath("$.data.connections[0].presentSeconds").value(800)));
        String second = read(connections("size=2&cursor=" + first)
                .andExpect(jsonPath("$.data.connections[*].connectionId", contains((int) c, (int) b))));
        connections("size=2&cursor=" + second)
                .andExpect(jsonPath("$.data.connections[*].connectionId", contains((int) a)))
                .andExpect(jsonPath("$.data.nextCursor").value(nullValue()));
        // 기본 20개: 한 번에 다
        connections("")
                .andExpect(jsonPath("$.data.connections", hasSize(5)))
                .andExpect(jsonPath("$.data.nextCursor").value(nullValue()));
        // 메이트 조건 (내 메이트 「목록으로 보기」)
        connections("mateId=2").andExpect(jsonPath("$.data.connections[*].connectionId", contains((int) e, (int) b)));
        connections("mateId=99").andExpect(jsonPath("$.data.connections", hasSize(0)));
    }

    @Test
    void connectionListByDayUsesMidnightAndRange() throws Exception {
        connection(1, "2026-11-03T14:59:00Z", 600, 500); // KST 11/3 23:59 → 11/3
        long early = connection(1, "2026-11-03T15:00:00Z", 600, 500); // KST 11/4 00:00 → 11/4
        long late = connection(2, "2026-11-04T14:59:00Z", 600, 500); // KST 11/4 23:59 → 11/4
        long next = connection(1, "2026-11-04T15:00:00Z", 600, 500); // KST 11/5 00:00 → 11/5

        connections("date=2026-11-04")
                .andExpect(jsonPath("$.data.connections[*].connectionId", contains((int) late, (int) early)));
        connections("from=2026-11-04&to=2026-11-05")
                .andExpect(
                        jsonPath("$.data.connections[*].connectionId", contains((int) next, (int) late, (int) early)));
        connections("from=2026-11-05").andExpect(jsonPath("$.data.connections[*].connectionId", contains((int) next)));
        connections("to=2026-11-03").andExpect(jsonPath("$.data.connections", hasSize(1)));
        connections("date=2026-11-04&mateId=1")
                .andExpect(jsonPath("$.data.connections[*].connectionId", contains((int) early)));
    }

    /** 시작 시각이 같으면 id 큰 순, 페이지 경계에서 빠지거나 겹치지 않는다 */
    @Test
    void connectionListTieBreaksById() throws Exception {
        long one = connection(1, "2026-11-04T10:00:00Z", 600, 500);
        long two = connection(2, "2026-11-04T10:00:00Z", 600, 500);
        String cursor = read(connections("size=1")
                .andExpect(jsonPath("$.data.connections[0].connectionId").value(two)));
        connections("size=1&cursor=" + cursor)
                .andExpect(jsonPath("$.data.connections[0].connectionId").value(one))
                .andExpect(jsonPath("$.data.nextCursor").value(nullValue()));
    }

    @Test
    void connectionListRejectsBadQuery() throws Exception {
        for (String q : List.of(
                "date=2026-11-04&from=2026-11-01",
                "from=2026-11-05&to=2026-11-04",
                "date=2026-13-01",
                "size=0",
                "size=51",
                "size=x",
                "cursor=not-a-cursor",
                "cursor=" + java.util.Base64.getUrlEncoder().encodeToString("x|1".getBytes()),
                "mateId=x")) {
            connections(q)
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
        }
        mvc.perform(get("/api/connections")).andExpect(status().isUnauthorized());
    }

    /** 응답의 nextCursor (다음 요청에 그대로) */
    static String read(ResultActions result) throws Exception {
        String next = com.jayway.jsonpath.JsonPath.read(
                result.andReturn().getResponse().getContentAsString(), "$.data.nextCursor");
        if (next == null) throw new AssertionError("nextCursor가 있어야 함");
        return next;
    }
}
