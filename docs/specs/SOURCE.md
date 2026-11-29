# 명세 원본과 노션 사본

원본은 이 레포의 `docs/specs/`다 (2026-11-04부터, ADR 0013. 그 전에는 노션이 원본이었다).
명세를 바꿀 때는 `api.md`·`schema.sql`을 고치는 작은 명세 PR을 올리고 기능 PR보다 먼저 머지한다. 머지되면 spec-sync 스킬로 노션 사본에 반영한다.
노션은 프론트·기획이 보는 **읽기 전용 사본**이다. 노션에서 고치지 않는다.

| 레포 파일 (원본) | 노션 사본 | 반영 방법 |
|---|---|---|
| `api.md` | 시연 API 최종본 (11/7): https://app.notion.com/p/40cb9a07e5928153a1a9cc534c62d0b7 | `## 공통 규칙` → 상위 페이지의 '공통 규칙' 섹션. `## <순서>. ...` 섹션 → 인라인 DB `collection://7f4b9a07-e592-8337-842e-074721ec80cf`에서 같은 '순서'의 행(속성: 분류·설명·와이어프레임, 그리고 페이지 본문) |
| `schema.sql` | DB: https://app.notion.com/p/40db9a07e59280abad14da2dde00c864 | 맨 위 안내 주석을 뺀 나머지를 페이지의 SQL 코드 블록에 |
| `flow.md`, `skeleton-plan.md`, `judgment-backlog.md` | 없음 | 레포에만 |

노션 사본 반영: 2026-11-29 `b9e0127` (16 Aliving2D 의상 교체 `setOutfit` #265, 13 남은 옛 일정도 대화에 넣지 않음 #288, DB 페이지 `user_memories` 주석. 같이 맞춘 노션 사본: 코드 지도의 공부 시절 이름 · 계약 정리 #289 · #290). 그 전: 2026-11-29 `f19ce87` (메이트 표정 목록을 모델 표정 8개로 #285 · #286: 19 `emotion` 설명 · 예시, 20 예시. 19 예시 지문의 '멈추다' 오타도 레포대로. schema.sql은 안 바뀌어 DB 페이지는 `3da0259` 그대로). 그 전: 2026-11-29 `3da0259` (버튼으로 받는 출석 #278 · #279: 새 행 52 출석 상태 · 53 오늘 출석하기, 33 '크레딧 규칙' · `attendanceGrantedNow`, 8 메모, 22 취소 문구, 43 `ATTENDANCE`, DB 페이지 `credit_grants` 주석. 같이 맞춘 노션 사본: 코드 지도 credit 줄 · 크레딧 규칙 표, 프론트 연동 가이드 화면 표 · 에러 코드 · 변경 이력). 그 전: 2026-11-29 `3855992` + `ba47d4c`(#276)의 남은 문구 (스터디 시절 문구 정리 #273: 칸 설명 · 와이어프레임 · 18 옛 이벤트 묶음 삭제 · 19 trigger · 20 · 22 · 23 · 28 예시, DB 페이지 주석. 노션에서만: 12 · 13 · 14 이름에 '(삭제)', 13 · 14 옛 와이어프레임 비움, 빈 '새 페이지' 행 휴지통, 분류 옵션 '공부 세션' · '리포트' 삭제, DB 페이지 옛 첨부 파일 삭제 · 코드 블록 sql. 같이 다시 쓴 노션 사본: 코드 지도(`ARCHITECTURE.md` 626c5fe로 통째로), 프론트 연동 가이드(베타 기준, 옛 스모크 JSON 삭제), 결정 기록(ADR 0001~0041)). 그 전: 2026-11-29 `6a0d2af` (1 약관 필수 3종 + 선택 1종 #266, 16 · 17 `episode` · `outfit`과 20 '배경'의 에피소드 배경 #261, 50 장면마다 배경 · 의상 · 장소 · 한 줄 소개 · 대사 예시 · 열린 때 #261 · #268, 51 장면은 연결 시작에서 정함. 16~23 분류 · 설명(#260)은 이미 반영돼 있었음. DB 페이지에 `character_outfits` · `terms.code` · `mate_connection_episodes` 주석, 프론트 연동 가이드의 16 · 20 메모 · 변경 이력. 코드 지도는 여전히 보류). 그 전: 2026-11-29 `577d3d5` (12/1 베타 전환 전체를 한 번에: 11/07 이후 명세 커밋 28개. 기존 행 21개 갱신(3~6 · 8~14 · 16~23 · 27 · 28), 새 행 23개(29~51), 12 · 13 · 14는 행을 지우지 않고 '삭제' 표시, 공통 규칙 `{success, data}` · `CONNECTION_*`, DB 페이지 SQL 전체, 프론트 연동 가이드의 경로 · 에러 코드 · narration · 이벤트 4종. 코드 지도는 노션에만 있는 내용이 있어 보류(사람 판단)). 그 전: 2026-11-07 `9c629f4` (20 대화 호감도: 말의 종류는 결정 모델이 고름 #159, 8종 → 12종 · 점수폭 · 하루 +25 #161. schema.sql `character_profiles.lab_edited_at` #152 · relation_logs CHAT 주석을 DB 페이지에. 코드 지도의 말 종류 판정 · 호감도 표 · 설정값 표, 프론트 연동 가이드의 호감도 임시값 · 변경 이력). 그 전: `6457c23` (20 답 길이 문장 수를 운영 설정으로 #146. schema.sql은 안 바뀌어 DB 페이지는 `23dbbfa` 그대로. 코드 지도 설정값 표에 `reply-min-sentences` · `reply-max-sentences`). 그 전: `27351bd` (19 · 20 · 22 · 28 LLM 마감 7초, 19 상태 반응에 넣는 것 · 대사 한두 문장 #143. schema.sql은 안 바뀌어 DB 페이지는 `23dbbfa` 그대로. 같이 맞춘 노션 사본: 코드 지도(`docs/ARCHITECTURE.md`), 프론트 연동 가이드, 결정 기록 요약). 그 전: `23dbbfa` (11 홈 카드 `profileImageUrl`에 캐릭터 전신 그림 #136 · #139, 19 · 20 표정은 결정 모델이 고름 #132. schema.sql `characters.home_image_url` 추가 · `expression_fallbacks` → `expression_guide`를 DB 페이지에). 그 전: `1fa0d3c` (20 답 길이 3~6문장, #129. schema.sql은 안 바뀌어 DB 페이지는 `48aea0c` 그대로). 그 전: `48aea0c` (schema.sql 운영 설정 `relation_settings` · `dialogue_settings`를 DB 페이지에. api.md는 노션 주소 한 줄뿐이라 API 행은 그대로). 그 전: `2366f25` (28 메시지 전송 스트리밍 DB 행 추가, 20 속도 제한 1분 30번, schema.sql `character_profiles.lore`를 DB 페이지에, 프론트 연동 가이드 7장 스트리밍 · 속도 제한 · 처리 중 재전송). 그 전: `b207fb6` (회원 탈퇴 27. DB 행 추가, HTTP method에 DELETE 선택지 추가. schema.sql은 안 바뀌어 DB 페이지는 `bea3ecd` 그대로). 그 전: `bea3ecd` (최종 정리: 아바타 9 · 16, 룸 배너 12, 목표 시간 최소 3분 16, 예시 JSON 18~20, 공부 포기 22, schema.sql 엔진 · 세계관 제거 · content_version · last_severe_at. 프론트 연동 가이드 페이지 새로), `f0d9a0b`. 노션 상위 페이지와 DB 페이지 맨 위에도 같은 커밋을 적는다.

## 이력 (노션이 원본이던 때, spec-sync로 가져옴)
- 7차(11-04): 동작 이벤트 3종 DROWSY · YAWN · WAVE. API 18·19번, schema.sql `session_events.type`·주석
- 6차(11-03): API 11번 todayStudySeconds
- 5차: 공통 규칙 404·405·형 변환, API 4·13·14·16·19·20·24번
- 4차: 명세 충돌 정리. 공통 규칙, API 6·7·12·14·16~20·22번, schema.sql 주석
- 3차: API 19·20번
- 2차: API 1·4·6·23번, schema.sql `study_sessions.closing_line`
