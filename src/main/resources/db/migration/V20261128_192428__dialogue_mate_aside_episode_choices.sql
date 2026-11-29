-- 모듈: dialogue (담당: seunghee)
-- 이 파일이 develop에 머지되면 수정 금지. 변경은 새 마이그레이션으로.
-- 컬럼 변경은 확장(추가) → 이전 → 제거 순서로 나눌 것.

-- 메이트 답장의 숨긴 칸 (ADR 0039): 속마음 · 행동 · 표정. 화면에는 content(대사)만, 다음 턴 프롬프트에는 이것까지 넣어
-- 앞 턴의 속마음 · 동작을 이어 가게 한다. 메이트 구조가 아닌 답장 · 사용자 말은 null
ALTER TABLE chat_messages ADD COLUMN aside text;

-- 에피소드 고르기 (api.md 51): 에피소드가 다 열린 뒤 사용자가 고른 장면. 없으면 열린 것 중 마지막 에피소드
CREATE TABLE mate_episode_choices (
    user_id      bigint      NOT NULL,
    character_id bigint      NOT NULL,
    episode_code text        NOT NULL,
    updated_at   timestamptz NOT NULL,
    PRIMARY KEY (user_id, character_id)
);
