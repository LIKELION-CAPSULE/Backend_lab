-- 모듈: dialogue (담당: seunghee)
-- 이 파일이 develop에 머지되면 수정 금지. 변경은 새 마이그레이션으로.
-- 컬럼 변경은 확장(추가) → 이전 → 제거 순서로 나눌 것.

-- 파이프라인 v10 (ADR 0056): 한 연결의 대화 상태. 화제 상태 · 마지막 질문 · 그만 꺼낼 낱말 · 최근 행동 · 상대 기분 · 꺼내 둔 얘기를
-- jsonb 하나로. 모델에는 가지 않고 코드 · 결정 모델(Jev)만 읽는다. 연결이 끝나면 지운다.
-- (같은 이름의 옛 테이블은 2026-11-05 ENGINE 파이프라인과 함께 지워졌다. 모양이 다르다)
CREATE TABLE dialogue_states (
    connection_id bigint      PRIMARY KEY,              -- 다른 모듈(session) 테이블이라 FK 아님
    state         jsonb       NOT NULL,
    updated_at    timestamptz NOT NULL DEFAULT now()
);
