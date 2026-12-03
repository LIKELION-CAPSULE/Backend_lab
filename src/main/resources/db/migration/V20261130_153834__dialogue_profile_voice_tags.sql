-- 모듈: dialogue (담당: seunghee)
-- 이 파일이 develop에 머지되면 수정 금지. 변경은 새 마이그레이션으로.
-- 컬럼 변경은 확장(추가) → 이전 → 제거 순서로 나눌 것.

-- 목소리 태그 (ADR 0045): 메이트 답의 '목소리:' 줄이 고르는 이름 → 음성 공급자 태그
ALTER TABLE character_profiles ADD COLUMN voice jsonb NOT NULL DEFAULT '{}';

