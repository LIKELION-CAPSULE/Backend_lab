-- 모듈: credit (담당: seonguk)
-- 이 파일이 develop에 머지되면 수정 금지. 변경은 새 마이그레이션으로.
-- 컬럼 변경은 확장(추가) → 이전 → 제거 순서로 나눌 것.

-- 운영 지급 크레딧 (schema.sql 2026-11-29, ADR 0049): 종류 BUSINESS + 누가 · 왜 줬는지 기록

ALTER TABLE credit_grants DROP CONSTRAINT credit_grants_kind_check;
ALTER TABLE credit_grants ADD CONSTRAINT credit_grants_kind_check
    CHECK (kind IN ('ATTENDANCE', 'INVITE', 'BUSINESS'));

ALTER TABLE credit_ledger DROP CONSTRAINT credit_ledger_type_check;
ALTER TABLE credit_ledger ADD CONSTRAINT credit_ledger_type_check
    CHECK (type IN ('ATTENDANCE', 'INVITE', 'BUSINESS', 'USE', 'EXPIRE'));

-- 이름 없이 만든 표 단위 CHECK라 정의로 찾아 지운다
DO $$
DECLARE c text;
BEGIN
    SELECT conname INTO STRICT c FROM pg_constraint
    WHERE conrelid = 'credit_ledger'::regclass AND contype = 'c'
      AND pg_get_constraintdef(oid) LIKE '%change > 0%';
    EXECUTE format('ALTER TABLE credit_ledger DROP CONSTRAINT %I', c);
END $$;
ALTER TABLE credit_ledger ADD CONSTRAINT credit_ledger_change_sign_check
    CHECK ((change > 0) = (type IN ('ATTENDANCE', 'INVITE', 'BUSINESS')));

CREATE TABLE credit_business_grants (
    id          bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    user_id     bigint      NOT NULL REFERENCES users (id),
    grant_id    bigint      NOT NULL UNIQUE REFERENCES credit_grants (id),
    amount      int         NOT NULL CHECK (amount > 0),
    reason      text        NOT NULL CHECK (char_length(reason) BETWEEN 1 AND 200),
    granted_by  text        NOT NULL CHECK (char_length(granted_by) BETWEEN 1 AND 50),
    created_at  timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX idx_credit_business_grants_user ON credit_business_grants (user_id);
