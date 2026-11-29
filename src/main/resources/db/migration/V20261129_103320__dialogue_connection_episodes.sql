-- 모듈: dialogue (담당: seunghee)
-- 이 파일이 develop에 머지되면 수정 금지. 변경은 새 마이그레이션으로.
-- 컬럼 변경은 확장(추가) → 이전 → 제거 순서로 나눌 것.

-- 연결마다 쓰는 에피소드 (2026-11-29): 그 연결에서 처음 말할 때(인사 · 첫 답장) 정하고 연결이 끝날 때까지 그대로 쓴다.
-- 친밀도가 오르거나 사용자가 에피소드를 새로 골라도(api.md 50) 다음 연결부터 바뀐다. connection_id는 session 모듈의 연결 id(FK 없음)
CREATE TABLE mate_connection_episodes (
    connection_id bigint      PRIMARY KEY,
    user_id       bigint      NOT NULL,   -- 탈퇴 때 지우려고 (다른 모듈 테이블과 JOIN하지 않는다)
    character_id  bigint      NOT NULL,
    episode_code  text        NOT NULL,
    created_at    timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX idx_mate_connection_episodes_user ON mate_connection_episodes (user_id);

