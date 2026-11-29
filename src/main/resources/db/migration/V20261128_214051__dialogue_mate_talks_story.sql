-- 모듈: dialogue (담당: seunghee)
-- 이 파일이 develop에 머지되면 수정 금지. 변경은 새 마이그레이션으로.
-- 컬럼 변경은 확장(추가) → 이전 → 제거 순서로 나눌 것.

-- 메이트가 먼저 꺼내는 얘기 중 장면에 묶이지 않는 것 (ADR 0040, profile.yml의 talks · story).
-- {"talks": [{title, line, notes, fromStage}], "story": [같은 모양, 순서대로]}. 장면에 묶인 것은 episodes 항목 안에 있다
-- (episodes 항목에 tone · lore · talks · dialogues 키가 늘었다: jsonb라 칸은 그대로)
ALTER TABLE character_profiles ADD COLUMN mate jsonb NOT NULL DEFAULT '{}';
