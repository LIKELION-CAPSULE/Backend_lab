-- 모듈: dialogue (담당: seunghee)
-- 이 파일이 develop에 머지되면 수정 금지. 변경은 새 마이그레이션으로.
-- 컬럼 변경은 확장(추가) → 이전 → 제거 순서로 나눌 것.

-- 2026-11-30 (ADR 0047, 메이트 대화 흐름 잇기)
-- 1) 19 상태 반응 대사도 chat_messages에 남긴다: 다음 답장 · 반응 · 흐름 카드가 메이트가 방금 한 말을 안다.
--    reaction = 19의 trigger 이름(AWAY · AWAY_2 · RETURN · IDLE). 답장(20)은 null. 32 대화방 기록에는 나오지 않는다
ALTER TABLE chat_messages ADD COLUMN reaction text;
COMMENT ON COLUMN chat_messages.reaction IS 'CHARACTER만: 19 상태 반응이면 trigger 이름 (AWAY · AWAY_2 · RETURN · IDLE). 답장은 null. 32 목록에서 빠지고 프롬프트 · 흐름 카드에는 들어감';

-- 2) 캐릭터 설정 시더가 version 숫자 대신 파일 본문 해시로 바뀐 것을 안다 (사람이 version을 안 올려도 들어감)
ALTER TABLE character_profiles ADD COLUMN content_hash text;
COMMENT ON COLUMN character_profiles.content_hash IS 'characters/<code>/profile.yml 본문 sha256. 시더가 이 값과 다를 때만 다시 불러옴 (null = 해시 도입 전)';
