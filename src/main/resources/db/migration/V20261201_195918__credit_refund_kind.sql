-- 모듈: credit (담당: seonguk)
-- 이 파일이 develop에 머지되면 수정 금지. 변경은 새 마이그레이션으로.
-- 컬럼 변경은 확장(추가) → 이전 → 제거 순서로 나눌 것.

-- 보이스 환불 (api.md 28 '음성', 34, ADR 0056): 음성이 끝까지 못 나간 턴의 보이스 20을 사라지지 않는 크레딧으로 돌려준다.
-- source = 'voice:<requestId>'로 한 번만
ALTER TABLE credit_grants DROP CONSTRAINT credit_grants_kind_check;
ALTER TABLE credit_grants ADD CONSTRAINT credit_grants_kind_check
    CHECK (kind IN ('ATTENDANCE', 'INVITE', 'BUSINESS', 'REFUND'));

-- 이름 없이 만든 표 단위 CHECK라 정의로 찾아 지운다
DO $$
DECLARE c text;
BEGIN
    SELECT conname INTO STRICT c FROM pg_constraint
    WHERE conrelid = 'credit_grants'::regclass AND contype = 'c'
      AND pg_get_constraintdef(oid) LIKE '%source IS NOT NULL%';
    EXECUTE format('ALTER TABLE credit_grants DROP CONSTRAINT %I', c);
END $$;
ALTER TABLE credit_grants ADD CONSTRAINT credit_grants_source_check
    CHECK ((kind IN ('INVITE', 'REFUND')) = (source IS NOT NULL));
CREATE UNIQUE INDEX uq_credit_grants_refund ON credit_grants (user_id, source) WHERE kind = 'REFUND';

ALTER TABLE credit_ledger DROP CONSTRAINT credit_ledger_type_check;
ALTER TABLE credit_ledger ADD CONSTRAINT credit_ledger_type_check
    CHECK (type IN ('ATTENDANCE', 'INVITE', 'BUSINESS', 'REFUND', 'USE', 'EXPIRE'));
ALTER TABLE credit_ledger DROP CONSTRAINT credit_ledger_change_sign_check;
ALTER TABLE credit_ledger ADD CONSTRAINT credit_ledger_change_sign_check
    CHECK ((change > 0) = (type IN ('ATTENDANCE', 'INVITE', 'BUSINESS', 'REFUND')));
