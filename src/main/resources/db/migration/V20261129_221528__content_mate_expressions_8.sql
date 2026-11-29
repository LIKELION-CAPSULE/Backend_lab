-- 모듈: content (담당: seonguk)
-- 이 파일이 develop에 머지되면 수정 금지. 변경은 새 마이그레이션으로.
-- 컬럼 변경은 확장(추가) → 이전 → 제거 순서로 나눌 것.

-- 메이트 표정 = 모델 표정 8개 (2026-11-29 승희, 사용자 요청). 대화 설정(characters/<code>/profile.yml expressions)의 이름이
-- 반응 표 trigger로 그대로 오므로, 채린 · 서도현 모델에 '감정 이름 → 같은 이름의 표정 파일' 행을 채운다.
-- 표정 파일은 이름(Cubism) 또는 한국어 이름표(Aliving2D, name은 영문)로 찾는다. 파일이 없거나 이미 행이 있으면 건너뛴다.
-- 옛 4개 이름(짜증 · 부끄러움)의 행은 더 안 쓰지만 지우지 않는다 (지난 대화 기록의 emotion 값)
INSERT INTO live2d_reaction_maps (model_id, trigger_type, expression_id)
SELECT c.model_id, m.emotion, e.id
FROM characters c
         JOIN (VALUES ('삐짐'), ('행복'), ('경멸'), ('하품'), ('화남'), ('웃음'), ('수줍음'), ('집중')) AS m (emotion) ON true
         JOIN LATERAL (SELECT x.id
                       FROM live2d_expressions x
                       WHERE x.model_id = c.model_id
                         AND (x.name = m.emotion OR x.label = m.emotion)
                       ORDER BY x.id
                       LIMIT 1) e ON true
WHERE c.name IN ('채린', '서도현')
  AND c.model_id IS NOT NULL
  AND NOT EXISTS (SELECT 1
                  FROM live2d_reaction_maps r
                  WHERE r.model_id = c.model_id
                    AND r.trigger_type = m.emotion
                    AND r.intensity IS NULL);
