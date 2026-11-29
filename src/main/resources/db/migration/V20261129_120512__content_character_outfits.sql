-- 모듈: content (담당: seonguk)
-- 이 파일이 develop에 머지되면 수정 금지. 변경은 새 마이그레이션으로.
-- 컬럼 변경은 확장(추가) → 이전 → 제거 순서로 나눌 것.

-- 메이트 의상 (ADR 0041 2026-11-29 추가). 에피소드(character_profiles.episodes[].outfit)가 code로 가리킨다. 관리용 API로 통째로 등록.
-- model_id가 있으면 연결 시작(16) · 이어하기(17)의 메이트 모델이 그 의상 모델. 없으면 메이트 기본 모델
CREATE TABLE character_outfits (
    id           bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    character_id bigint  NOT NULL REFERENCES characters (id) ON DELETE CASCADE,
    code         text    NOT NULL,
    name         text    NOT NULL,
    image_url    text,
    model_id     bigint  REFERENCES live2d_models (id),
    sort_order   int     NOT NULL DEFAULT 0,
    is_active    boolean NOT NULL DEFAULT true,
    UNIQUE (character_id, code)
);

