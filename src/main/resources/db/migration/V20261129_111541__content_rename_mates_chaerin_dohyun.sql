-- 모듈: content (담당: seonguk)
-- 이 파일이 develop에 머지되면 수정 금지. 변경은 새 마이그레이션으로.
-- 컬럼 변경은 확장(추가) → 이전 → 제거 순서로 나눌 것.

-- 메이트 이름을 대화 설정과 맞춘다 (2026-11-29 승희, 사용자 요청): 말포이 → 채린, 서진 → 서도현.
-- 대화 설정(characters/<code>/profile.yml)은 이름(characterName)으로 캐릭터 행을 찾아 붙는다. 이름이 다르면 그 메이트는 설정 없이 답한다.
-- 로컬 · 테스트 · 공용 개발 DB는 시드(R__demo_content.sql)가 이미 바꿨다. 운영처럼 시드가 없는 DB를 위해 이름으로 찾아 바꾼다
-- (id는 DB마다 다르다). 해당 행이 없으면 아무것도 안 바뀐다.

-- 말포이 전용 문구 · 그림은 지운다 (채린 그림은 에셋을 받은 뒤 관리 API로). 한 줄 소개 · 해시태그는 PM 캐릭터 시트에서
UPDATE characters
SET name              = '채린',
    intro             = NULL,
    world             = NULL,
    my_role           = NULL,
    one_liner         = '담임이 정해 준 방과 후 짝꿍',
    hashtags          = '{쌀쌀맞음, 자존심, 속은 다정함}',
    profile_image_url = CASE WHEN profile_image_url LIKE '%malfoy%' THEN NULL ELSE profile_image_url END,
    home_image_url    = CASE WHEN home_image_url LIKE '%malfoy%' THEN NULL ELSE home_image_url END
WHERE name = '말포이'
  AND NOT EXISTS (SELECT 1 FROM characters WHERE name = '채린');

UPDATE characters
SET name      = '서도현',
    one_liner = '어릴 때부터 같은 동네에서 자란 남사친',
    hashtags  = '{무뚝뚝함, 세심함, 은근히 장난스러움}'
WHERE name = '서진'
  AND NOT EXISTS (SELECT 1 FROM characters WHERE name = '서도현');

-- 채린 표정 이름(대화 설정 expressions) → 그 모델의 표정 파일 (표정 파일 이름표로 찾는다. 없으면 안 넣는다).
-- 웃음 → 웃음, 짜증 → 삐짐, 부끄러움 → 수줍음. '기본'은 행이 없다(표정 파일 없이 기본 얼굴). 확정 필요: 짜증을 화남으로 할지
INSERT INTO live2d_reaction_maps (model_id, trigger_type, expression_id)
SELECT c.model_id, m.emotion, e.id
FROM characters c
         JOIN (VALUES ('웃음', '웃음'), ('짜증', '삐짐'), ('부끄러움', '수줍음')) AS m (emotion, file_name) ON true
         JOIN live2d_expressions e ON e.model_id = c.model_id AND e.name = m.file_name
WHERE c.name = '채린'
  AND c.model_id IS NOT NULL
  AND NOT EXISTS (SELECT 1 FROM live2d_reaction_maps r WHERE r.model_id = c.model_id AND r.trigger_type = m.emotion);

