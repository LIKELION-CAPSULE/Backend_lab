package com.capsule.dialogue.repository;

import java.time.Instant;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** 사용자가 고른 에피소드 (mate_episode_choices, api.md 51). 사용자 · 메이트당 한 줄 */
@Repository
@RequiredArgsConstructor
public class EpisodeChoiceRepository {

    private final JdbcClient jdbc;

    public Optional<String> find(long userId, long characterId) {
        return jdbc.sql("SELECT episode_code FROM mate_episode_choices WHERE user_id = ? AND character_id = ?")
                .params(userId, characterId)
                .query(String.class)
                .optional();
    }

    public void save(long userId, long characterId, String episodeCode, Instant now) {
        jdbc.sql("""
                        INSERT INTO mate_episode_choices (user_id, character_id, episode_code, updated_at)
                        VALUES (?, ?, ?, ?)
                        ON CONFLICT (user_id, character_id) DO UPDATE SET episode_code = EXCLUDED.episode_code,
                                                                         updated_at = EXCLUDED.updated_at
                        """)
                .params(userId, characterId, episodeCode, java.sql.Timestamp.from(now))
                .update();
    }

    /**
     * 이 연결의 에피소드 (mate_connection_episodes): 처음 부를 때 episodeCode로 정하고, 그 뒤로는 연결이 끝날 때까지 그 값.
     * 에피소드는 다음 접속에서 바뀐다 (2026-11-29). 동시에 처음 불러도 먼저 넣은 쪽이 이긴다
     */
    public String forConnection(long connectionId, long userId, long characterId, String episodeCode) {
        jdbc.sql("""
                        INSERT INTO mate_connection_episodes (connection_id, user_id, character_id, episode_code)
                        VALUES (?, ?, ?, ?) ON CONFLICT (connection_id) DO NOTHING
                        """).params(connectionId, userId, characterId, episodeCode).update();
        return jdbc.sql("SELECT episode_code FROM mate_connection_episodes WHERE connection_id = ?")
                .param(connectionId)
                .query(String.class)
                .single();
    }

    /**
     * 이 사용자가 이 메이트의 이 장면으로 시작한 연결 수 (16 intro: 이번 연결을 넣은 뒤 1이면 처음, 2026-12-03). 장면 고정 전(11/29 전)에
     * 시작한 연결은 행이 없어 세지 않는다
     */
    public int connectionsWith(long userId, long characterId, String episodeCode) {
        return jdbc.sql("""
                        SELECT count(*) FROM mate_connection_episodes
                        WHERE user_id = ? AND character_id = ? AND episode_code = ?
                        """)
                .params(userId, characterId, episodeCode)
                .query(Integer.class)
                .single();
    }

    /** 이 연결에 고정한 에피소드 (읽기만). 장면을 정하기 전에 시작한 연결이면 empty */
    public Optional<String> ofConnection(long connectionId) {
        return jdbc.sql("SELECT episode_code FROM mate_connection_episodes WHERE connection_id = ?")
                .param(connectionId)
                .query(String.class)
                .optional();
    }

    /** 탈퇴: 고른 에피소드 · 연결별 에피소드 */
    public void deleteByUserId(long userId) {
        jdbc.sql("DELETE FROM mate_episode_choices WHERE user_id = ?")
                .param(userId)
                .update();
        jdbc.sql("DELETE FROM mate_connection_episodes WHERE user_id = ?")
                .param(userId)
                .update();
    }
}
