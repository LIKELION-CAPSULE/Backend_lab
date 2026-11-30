-- 모듈: content (담당: seonguk)
-- 이 파일이 develop에 머지되면 수정 금지. 변경은 새 마이그레이션으로.
-- 컬럼 변경은 확장(추가) → 이전 → 제거 순서로 나눌 것.

-- 옛 이름 '서진' 정리 (2026-11-30). 남학생 메이트는 서도현이다(#258). 모델 묶음도 버킷 seojin/ → dohyun/으로 옮겼고
-- (관리 API, 서도현 = dohyun/v1) seojin/ 폴더는 지웠다. 그래서 seojin/을 가리키는 모델 행은 더는 열리지 않는다.

-- 1. 이름 정리 전에 따로 만들어진 옛 '서진' 메이트 행(#267에서 숨김)은 서도현과 같은 사람이다.
--    옛 연결 기록이 가리켜 지우지 않는다: 이름을 서도현으로, 숨긴 채로, 지운 모델은 뗀다
--    (모델이 없는 메이트는 준비 중이어야 한다: characters_model_required).
--    숨긴 행은 대화 설정이 붙는 행을 고를 때 빠지므로(활성 행만) 이름이 같아도 설정이 붙는 서도현은 그대로다.
--    활성 서도현이 없는 DB(로컬 · 테스트에는 '서진' 행 자체가 없다)에서는 아무것도 안 바뀐다
UPDATE characters
SET name        = '서도현',
    is_active   = false,
    coming_soon = true,
    model_id    = NULL
WHERE name = '서진'
  AND EXISTS (SELECT 1 FROM characters c WHERE c.name = '서도현' AND c.is_active);

-- 2. 지운 seojin/ 폴더의 모델 행. 어디에도 붙어 있지 않은 것만 지운다(표정 · 모션 · 반응 행은 함께 지워진다).
--    아직 메이트 · 의상 · 아바타가 쓰고 있으면 남긴다: 관리 API로 새 모델을 붙인 뒤 다시 정리
DELETE FROM live2d_models m
WHERE m.storage_prefix LIKE 'seojin/%'
  AND NOT EXISTS (SELECT 1 FROM characters c WHERE c.model_id = m.id)
  AND NOT EXISTS (SELECT 1 FROM character_outfits o WHERE o.model_id = m.id)
  AND NOT EXISTS (SELECT 1 FROM avatars a WHERE a.model_id = m.id);
