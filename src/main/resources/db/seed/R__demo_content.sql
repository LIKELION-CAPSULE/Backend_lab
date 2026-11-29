-- 로컬·테스트 전용 예시 시드 (skeleton-plan A6). local/test 프로필에서만 Flyway가 읽는다. 배포 DB에는 들어가지 않음
-- 반복 마이그레이션(R__): 내용이 바뀌면 다시 실행되므로 다시 실행해도 안전하게 쓴다
-- 값은 api.md 예시(메이트 1 · 준비 중 메이트 1 · 아바타). 캐릭터 1 = 채린, 캐릭터 2 = 서도현 (2026-11-29, 아래 characters).
--   배포 DB는 정식 마이그레이션 · 관리용 API로 따로 넣을 것
-- 이미지 칸은 CDN 상대 경로로 넣는다. 서버가 CAPSULE_CDN_BASE_URL을 붙여 내려줌 (schema.sql 이미지 칸 규칙, #105)
-- 캐릭터 1 Live2D(모델 1)는 실제 에셋 (2026-11-05, Supabase 버킷 live2d-model의 chaerin/v3/, #9. v1 · v2는 이전 판).
--   CAPSULE_CDN_BASE_URL=https://<project-ref>.supabase.co/storage/v1/object/public/live2d-model 이면 그대로 열린다
--   모션 파일은 없음 (api.md 19: 동작은 기본 동작뿐, motion은 보통 null). 반응은 표정만

-- 옛 가짜 모션 · 반응 행을 지우고 다시 넣는다 (반복 마이그레이션이라 이미 들어간 DB에도 맞춰지게)
DELETE FROM live2d_reaction_maps WHERE model_id = 1;
DELETE FROM live2d_motions WHERE model_id = 1;

-- 모두 Cubism 모델이라 format = CUBISM을 적어 둔다 (기본값이 ALIVING2D_V2로 바뀜, 2026-11-24)
INSERT INTO live2d_models (id, storage_prefix, model_json_path, scale, offset_x, offset_y, format) OVERRIDING SYSTEM VALUE
VALUES (1, 'chaerin/v3/', 'chaerin.model3.json', 1.00, 0, 12, 'CUBISM'), -- v3 (2026-11-06): v2 파일에 model3.json의 EyeBlink(ParamEyeLOpen · ParamEyeROpen) · LipSync(ParamMouthOpenY) 그룹만 채움
       -- 이전 판 v2 (2026-11-06): 머리카락 · 물리 파라미터 12개 추가, physics3 추가, 표정 8개 수정
       (2, 'haru/v1/', 'Haru.model3.json', 1.00, 0, 0, 'CUBISM'), -- 아바타: Live2D 공식 샘플 Haru (무료 소재 라이선스, 출처 표기 필요, 음성 참조 제거)
       -- 아바타 2 · 3 (2026-11-06): Live2D 공식 샘플 Hiyori PRO · Natori PRO. Haru와 같은 무료 소재 라이선스(Live2D 오리지널 캐릭터).
       --   api.md 9 아바타 조건(얼굴 트래킹 표준 파라미터 6개 + 팔 · 손 파라미터)을 둘 다 만족. 음성 파일 · 참조 없음.
       --   샘플 zip(cubism.live2d.com/sample-data/bin/<이름>/<이름>_ja.zip)의 runtime/을 버킷 live2d-model의 <이름>/v1/에 그대로 올린다
       (3, 'hiyori/v1/', 'hiyori_pro_t11.model3.json', 1.00, 0, 0, 'CUBISM'), -- 일러스트: かにビーム
       (4, 'natori/v1/', 'natori_pro_t06.model3.json', 1.00, 0, 0, 'CUBISM') -- 일러스트: 先崎真琴
ON CONFLICT (id) DO UPDATE SET storage_prefix = EXCLUDED.storage_prefix, model_json_path = EXCLUDED.model_json_path,
    scale = EXCLUDED.scale, offset_x = EXCLUDED.offset_x, offset_y = EXCLUDED.offset_y, format = EXCLUDED.format;

-- 모델 표정 파일 8개 (디자이너 파일 expression1~8 순서). 이름은 파일 이름표, 채린이 고르는 표정은 아래 반응 표에서 이어 준다
INSERT INTO live2d_expressions (id, model_id, name, file_path) OVERRIDING SYSTEM VALUE
VALUES (1, 1, '삐짐', 'exp/expression1.exp3.json'),
       (2, 1, '행복', 'exp/expression2.exp3.json'),
       (3, 1, '경멸', 'exp/expression3.exp3.json'),
       (4, 1, '하품', 'exp/expression4.exp3.json'),
       (5, 1, '화남', 'exp/expression5.exp3.json'),
       (6, 1, '웃음', 'exp/expression6.exp3.json'),
       (7, 1, '수줍음', 'exp/expression7.exp3.json'),
       (8, 1, '집중', 'exp/expression8.exp3.json')
ON CONFLICT (id) DO UPDATE SET model_id = EXCLUDED.model_id, name = EXCLUDED.name, file_path = EXCLUDED.file_path;

-- trigger: 18 응답의 '알아채는' 상태 이벤트(베타 4종 중 표정이 있는 것) + 19 · 20의 감정 이름 (schema.sql live2d_reaction_maps)
-- 이벤트별 표정은 예시값. 쉬는 시간 · 동작 이벤트(BREAK · DROWSY 등)는 베타에서 없어져 뺐다 (2026-11-29)
INSERT INTO live2d_reaction_maps (id, model_id, trigger_type, intensity, motion_id, expression_id) OVERRIDING SYSTEM VALUE
VALUES (1, 1, 'GREETING', NULL, NULL, 6),
       (2, 1, 'AWAY', 1, NULL, 3),
       (3, 1, 'AWAY', 2, NULL, 1),
       (4, 1, 'AWAY', 3, NULL, 1),
       (5, 1, 'RETURN', NULL, NULL, 6),
       -- 채린 표정 8개(characters/chaerin/profile.yml expressions) = 모델 표정 파일 이름 그대로 (2026-11-29). 나머지 5개는 맨 아래
       (6, 1, '웃음', NULL, NULL, 6),
       (7, 1, '삐짐', NULL, NULL, 1),
       (8, 1, '수줍음', NULL, NULL, 7)
ON CONFLICT (id) DO UPDATE SET model_id = EXCLUDED.model_id, trigger_type = EXCLUDED.trigger_type,
    intensity = EXCLUDED.intensity, motion_id = EXCLUDED.motion_id, expression_id = EXCLUDED.expression_id;

INSERT INTO avatars (id, model_id, name, thumbnail_url, sort_order) OVERRIDING SYSTEM VALUE
VALUES (1, 2, '기본 아바타',
        'haru/thumbnail.png', 1),
       (2, 3, '히요리', 'hiyori/thumbnail.png', 2), -- 썸네일은 Haru처럼 얼굴 중심 512×512 투명 PNG
       (3, 4, '나토리', 'natori/thumbnail.png', 3)
ON CONFLICT (id) DO UPDATE SET model_id = EXCLUDED.model_id, name = EXCLUDED.name,
    thumbnail_url = EXCLUDED.thumbnail_url, sort_order = EXCLUDED.sort_order;

-- 메이트 = 캐릭터 (2026-11-23 스터디룸 삭제). 2026-11-29: 캐릭터 1 말포이 → 채린, 캐릭터 2 서진 → 서도현.
--   이름은 대화 설정 characters/<code>/profile.yml의 characterName과 같아야 그 설정(에피소드 · 말투)이 붙는다
--   한 줄 소개 · 해시태그는 PM 캐릭터 시트(bible · 성격 제목)에서 그대로. 확정 필요: 화면용 문구 · 이미지 (에셋은 받은 뒤)
-- home_image_url = 옛 홈 카드 전신 그림. 메이트 카드는 card_image_url
-- 단계 이름은 PRD 8장 친밀도 표(채린 기준)
INSERT INTO characters (id, model_id, name, intro, profile_image_url, home_image_url, sort_order,
                        one_liner, hashtags, age_rating, stage_names)
    OVERRIDING SYSTEM VALUE
VALUES (1, 1, '채린', NULL, NULL, NULL, 1,
        '담임이 정해 준 방과 후 짝꿍', '{쌀쌀맞음, 자존심, 속은 다정함}', 'ALL',
        '{처음 만남, 아는 사이, 친구, 친한 친구, 단짝}')
ON CONFLICT (id) DO UPDATE SET model_id = EXCLUDED.model_id, name = EXCLUDED.name, intro = EXCLUDED.intro,
    profile_image_url = EXCLUDED.profile_image_url, home_image_url = EXCLUDED.home_image_url,
    sort_order = EXCLUDED.sort_order, one_liner = EXCLUDED.one_liner, hashtags = EXCLUDED.hashtags,
    age_rating = EXCLUDED.age_rating, stage_names = EXCLUDED.stage_names;

-- 남학생 메이트 서도현 (PRD 10장 자리, 옛 이름 서진). 모델은 Aliving2D로 만들어 관리용 API로 붙인다(ADR 0033)
--   여기서는 이름 · 순서 · 화면 문구만 맞춘다: 다시 돌아도 붙은 모델 · 준비 중 여부를 덮지 않게 (공용 개발 DB는 모델이 붙어 있음)
--   모델이 없는 DB(로컬 · 테스트)에서는 준비 중 카드. 확정 필요: 서도현의 단계 이름 (없으면 "단계 N")
INSERT INTO characters (id, model_id, name, sort_order, coming_soon, one_liner, hashtags) OVERRIDING SYSTEM VALUE
VALUES (2, NULL, '서도현', 2, true, '어릴 때부터 같은 동네에서 자란 남사친', '{무뚝뚝함, 세심함, 은근히 장난스러움}')
ON CONFLICT (id) DO UPDATE SET name = EXCLUDED.name, sort_order = EXCLUDED.sort_order,
    one_liner = EXCLUDED.one_liner, hashtags = EXCLUDED.hashtags;

-- 공용 개발 DB에는 관리 API로 만든 채린이 따로 있다(새 모델). 캐릭터 1(옛 말포이 행)까지 채린이면 이름이 겹쳐
-- 대화 설정(characterName 채린)이 어느 쪽에도 붙지 않는다 (2026-11-29 배포에서 확인). 그런 DB에서는 캐릭터 1을 말포이로 되돌리고 숨긴다.
-- 로컬 · 테스트처럼 채린이 캐릭터 1뿐이면 아무것도 안 바뀐다
UPDATE characters
SET name = '말포이', is_active = false
WHERE id = 1
  AND EXISTS (SELECT 1 FROM characters c WHERE c.name = '채린' AND c.id <> 1);

-- 관리 API로 만든 채린은 단계 이름 칸이 비어 있어 내 메이트(37) stageName이 null이었다 (프론트 요청 2026-11-29).
-- 빈 행에만 PRD 8장 이름을 채운다 (관리 API로 넣은 이름은 덮지 않음)
UPDATE characters
SET stage_names = '{처음 만남, 아는 사이, 친구, 친한 친구, 단짝}'
WHERE name = '채린' AND stage_names = '{}';

-- 공용 개발 DB에는 옛 남학생 메이트 '서진'(카드 이미지 없음)이 서도현과 따로 남아 있다. 서도현이 있으면 공개 목록(48 · 3)에서 숨긴다.
-- 지우지 않는다: 옛 연결 기록이 이 행을 가리킨다
UPDATE characters
SET is_active = false
WHERE name = '서진'
  AND EXISTS (SELECT 1 FROM characters c WHERE c.name = '서도현');

-- id를 직접 넣었으므로 시퀀스를 맞춘다 (안 하면 다음 INSERT가 id 1부터 시작해 충돌)
SELECT setval(pg_get_serial_sequence('live2d_models', 'id'), (SELECT max(id) FROM live2d_models));
SELECT setval(pg_get_serial_sequence('live2d_motions', 'id'), (SELECT max(id) FROM live2d_motions));
SELECT setval(pg_get_serial_sequence('live2d_expressions', 'id'), (SELECT max(id) FROM live2d_expressions));
SELECT setval(pg_get_serial_sequence('live2d_reaction_maps', 'id'), (SELECT max(id) FROM live2d_reaction_maps));

-- 채린 표정 8개 중 위에 없는 5개 (감정 이름 = 표정 파일 이름). id를 고정하지 않는다: 공용 개발 DB에는 관리 API로 넣은
-- 다른 모델의 행이 9번 이후에 있을 수 있어 고정 id면 덮어쓴다. 모델 1 행은 맨 위에서 다 지우고 다시 넣으므로 쌓이지 않는다
INSERT INTO live2d_reaction_maps (model_id, trigger_type, expression_id)
SELECT 1, e.name, e.id
FROM live2d_expressions e
WHERE e.model_id = 1
  AND e.name IN ('행복', '경멸', '하품', '화남', '집중');
SELECT setval(pg_get_serial_sequence('avatars', 'id'), (SELECT max(id) FROM avatars));
SELECT setval(pg_get_serial_sequence('characters', 'id'), (SELECT max(id) FROM characters));
