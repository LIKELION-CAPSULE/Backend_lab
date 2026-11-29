-- 모듈: dialogue (담당: seunghee)
-- 이 파일이 develop에 머지되면 수정 금지. 변경은 새 마이그레이션으로.
-- 컬럼 변경은 확장(추가) → 이전 → 제거 순서로 나눌 것.

-- 표정이 열리는 친밀도 단계 (ADR 0039, 캐릭터 시트 '해금 표정 4개'). {"웃음": 2}처럼. 없는 표정은 1단계부터.
-- 답장은 지금 단계에서 열린 표정만 고른다: 해금 전 표정이 먼저 보이지 않게
ALTER TABLE character_profiles ADD COLUMN expression_stages jsonb NOT NULL DEFAULT '{}';
