-- 모듈: ops (담당: seunghee)
-- 이 파일이 develop에 머지되면 수정 금지. 변경은 새 마이그레이션으로.
-- 컬럼 변경은 확장(추가) → 이전 → 제거 순서로 나눌 것.

-- 보낼 표 (ADR 0056, schema.sql '운영 신호'): 서버 이벤트(Mixpanel) · 알림(Slack)
CREATE TABLE ops_outbox (
    id              bigint      GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    sink            text        NOT NULL CHECK (sink IN ('MIXPANEL', 'SLACK')),
    target          text,
    payload         jsonb       NOT NULL,
    created_at      timestamptz NOT NULL DEFAULT now(),
    attempts        int         NOT NULL DEFAULT 0 CHECK (attempts >= 0),
    next_attempt_at timestamptz NOT NULL DEFAULT now(),
    sent_at         timestamptz,
    CHECK ((sink = 'SLACK') = (target IS NOT NULL))
);
CREATE INDEX idx_ops_outbox_pending ON ops_outbox (next_attempt_at) WHERE sent_at IS NULL;
