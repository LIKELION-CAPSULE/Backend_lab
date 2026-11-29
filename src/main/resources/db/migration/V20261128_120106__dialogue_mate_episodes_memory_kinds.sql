-- 모듈: dialogue (담당: seunghee)
-- 이 파일이 develop에 머지되면 수정 금지. 변경은 새 마이그레이션으로.
-- 컬럼 변경은 확장(추가) → 이전 → 제거 순서로 나눌 것.

-- 메이트 대화 구조 (ADR 0037): 에피소드(장면)와 기억 종류. 추가만 한다
-- 에피소드 [{"code", "title", "prompt"}]: 비어 있지 않은 캐릭터는 답장이 메이트 구조로 돈다
ALTER TABLE character_profiles ADD COLUMN episodes jsonb NOT NULL DEFAULT '[]';

-- 기억 종류: PROFILE(늘 넣음) · EVENT(키워드가 걸릴 때만) · THREAD(다음에 이어갈 이야기, 연결 첫 대화에)
ALTER TABLE character_memories
    ADD COLUMN kind text NOT NULL DEFAULT 'PROFILE' CHECK (kind IN ('PROFILE', 'EVENT', 'THREAD')),
    ADD COLUMN keywords text NOT NULL DEFAULT '',          -- 쉼표로 나눈 낱말. 사용자 말에 하나라도 있으면 꺼낸다 (로어북과 같은 방식)
    ADD COLUMN importance integer NOT NULL DEFAULT 2 CHECK (importance BETWEEN 1 AND 3);
