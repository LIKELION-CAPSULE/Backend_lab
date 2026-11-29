-- 모듈: dialogue (담당: seunghee)
-- 이 파일이 develop에 머지되면 수정 금지. 변경은 새 마이그레이션으로.
-- 컬럼 변경은 확장(추가) → 이전 → 제거 순서로 나눌 것.

-- 단계별 표정 해금을 뺀다 (2026-11-29 승희): 표정은 처음부터 전부 고른다.
-- V20261128_201445에서 더한 컬럼이고 develop에 머지되기 전이라 읽는 코드는 이미 없다
ALTER TABLE character_profiles DROP COLUMN expression_stages;

