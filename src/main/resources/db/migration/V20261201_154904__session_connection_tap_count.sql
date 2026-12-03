-- 모듈: session (담당: seonguk)
-- 이 파일이 develop에 머지되면 수정 금지. 변경은 새 마이그레이션으로.
-- 컬럼 변경은 확장(추가) → 이전 → 제거 순서로 나눌 것.

-- 쓰다듬기 횟수 (schema.sql 2026-12-01, api.md 21 · 22 · 23): heartbeat · 끊기로 받은 누적값 중 가장 큰 값
ALTER TABLE connections
    ADD COLUMN tap_count int NOT NULL DEFAULT 0 CHECK (tap_count >= 0);
