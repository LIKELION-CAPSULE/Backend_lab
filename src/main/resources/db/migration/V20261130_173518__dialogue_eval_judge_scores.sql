-- 모듈: dialogue (담당: seunghee)
-- 이 파일이 develop에 머지되면 수정 금지. 변경은 새 마이그레이션으로.
-- 컬럼 변경은 확장(추가) → 이전 → 제거 순서로 나눌 것.

-- 2026-11-30 실험실 평가 심사를 항목별 점수로: 어느 기준이 깨졌는지 숫자로 남긴다 (judge_score는 그대로 전체 점수)
ALTER TABLE llm_eval_results ADD COLUMN judge_scores jsonb;
COMMENT ON COLUMN llm_eval_results.judge_scores IS '심사 항목 → 0~10 점수 ({"일관성": 8, ...}). 항목 이름은 평가 기준(rubric) 줄 앞의 이름. 심사 전 결과 · 옛 형식은 null';
