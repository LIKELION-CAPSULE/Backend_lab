# 분석 이벤트 · 운영 알림 사전 (Mixpanel · Slack)

> 2026-12-01 처음 씀 (ADR 0056). 원본은 이 파일이다. 서버 이벤트는 백엔드 `ops` 모듈이 보내고, 프론트 이벤트는 프론트가 같은 이름 규칙으로 보낸다. 이름 · 속성을 바꿀 때는 이 파일을 먼저 고치는 명세 PR을 올린다(api.md와 같은 흐름).

## 원칙

1. **결과만 담는다.** "연결이 시작됐다 · 답이 왔다 · 연결이 끝났다"처럼 사용자가 겪은 일만. LLM 파이프라인 안쪽(프롬프트 · 카드 줄 · 답 형식 칸)은 담지 않는다. 파이프라인은 `pipeline_version` 속성 하나로만 보인다(ADR 0048: 답의 글을 바꾸면 버전이 오른다). 그래서 파이프라인이 바뀌어도 이벤트는 그대로다.
2. **사람을 알아볼 수 있는 값은 보내지 않는다.** 식별은 내부 사용자 id(`distinct_id` = `"<userId>"`)뿐. 닉네임 · 이메일 · 생년월일 · 대화 원문 · 피드백 글 · 기억은 보내지 않는다. 메이트 이름(채린 · 서도현)은 콘텐츠라 보낸다.
3. **돈 · 시간 · 단계는 서버가 보낸다.** 브라우저 광고 차단에 막히지 않고 값이 확정된 뒤라 정확하다. 화면 행동(본 것 · 누른 것)은 프론트가 보낸다.
4. **이벤트 수를 아낀다.** heartbeat(1분마다) · 스트리밍 조각 · 음성 조각은 이벤트로 보내지 않는다. 합계는 연결 끝 이벤트에 담는다.
5. **이름은 `snake_case`, 동사는 과거형**(`connection_started`). 속성도 `snake_case`.

## 모든 서버 이벤트에 붙는 속성

| 속성 | 값 |
|---|---|
| `distinct_id` | 사용자 id 문자열 |
| `time` | 일이 일어난 시각 (초) |
| `$insert_id` | 보낼 표 id (Mixpanel이 같은 이벤트를 두 번 세지 않게) |
| `source` | `server` |
| `app_env` | 서버 환경 (`RAILWAY_ENVIRONMENT_NAME`, 없으면 `local`) |
| `app_version` | 배포한 커밋 앞 7자리 (`RAILWAY_GIT_COMMIT_SHA`, 없으면 `dev`) |

## 서버 이벤트

| 이벤트 | 언제 (명세) | 속성 |
|---|---|---|
| `signup_completed` | 가입 완료 (3 이메일 · 49 카카오) | `method` (`EMAIL` · `KAKAO`) |
| `connection_started` | 연결 시작 (16) | `mate_id`, `mate_name`, `episode`, `stage`, `first_meet` |
| `message_answered` | 답장을 저장함 (20 · 28) | `mate_id`, `connection_id`, `mode` (`BASIC` · `ADVANCED`), `input_type`, `voice`, `fallback`, `safety_warning`, `pipeline_version`, `reply_chars`, `line_count`, `latency_ms`(요청부터 답 저장까지) |
| `mate_spoke` | 메이트가 먼저 한 말 (19 반응 · 말 걸기) | `mate_id`, `connection_id`, `trigger`, `intensity`, `llm`(LLM이 쓴 말인지, 아니면 미리 쓴 대사), `pipeline_version` |
| `connection_ended` | 연결 끝 (22 · 자동 마감) | `mate_id`, `connection_id`, `end_type`, `connected_seconds`, `present_seconds`, `away_seconds`, `message_count`, `return_count`, `tap_count`, `stage_before`, `stage_after`, `stage_up` |
| `credits_spent` | 크레딧 사용 (20 · 28 고급 · 보이스) | `amount`, `reason` (`VOICE` · `ADVANCED` · `VOICE_ADVANCED`) |
| `credits_granted` | 출석 크레딧 (53) · 보이스 환불 (28 '음성', 2026-12-01) | `kind` (`ATTENDANCE` · `REFUND`), `amount` |
| `chat_limit_reached` | 기본 모드 하루 상한에 닿음 (20 '하루 상한', 2026-12-01) | `limit` |
| `message_reported` | 답장 신고 (41) | `mate_id`, `category` |
| `message_deleted` | 메시지 지우기 (55) | `mate_id` |

취소한 연결(22 `CANCELLED`)은 `connection_ended`를 `end_type: CANCELLED`로 보낸다(퍼널에서 '전화 받기 직후 취소'를 본다).

## 프론트 이벤트 (프론트 팀이 붙인다, 제안)

로그인한 뒤 `mixpanel.identify("<userId>")`로 서버와 같은 `distinct_id`를 쓴다. 모든 이벤트에 `source: web`. 로그인 전 행동은 Mixpanel 익명 id로 쌓이고 identify 때 이어진다.

| 이벤트 | 언제 | 속성 |
|---|---|---|
| `page_viewed` | 화면이 열림 | `screen` (SCR 번호 · 경로) |
| `onboarding_step` | 온보딩 단계 지남 | `step` |
| `mate_viewed` | 메이트 상세 (31) | `mate_id` |
| `voice_sample_played` | 목소리 듣기 | `mate_id` |
| `call_screen_opened` | 연결 화면이 그려짐 | `mate_id`, `load_ms`(Live2D까지) |
| `mate_tapped` | 메이트 누르기 | `mate_id`, `episode` |
| `voice_toggled` · `camera_toggled` · `pip_toggled` | 통화 중 켜고 끔 | `on` |
| `chat_panel_opened` | 채팅 패널 | `mate_id` |
| `tour_step` | 사용법 투어 | `step` |
| `error_shown` | 사용자에게 오류 문구가 보임 | `code` (서버 에러 코드) |

## Slack 알림

> 2026-12-06 (ADR 0060): Webhook 다섯 개 → 봇 토큰 하나(`CAPSULE_SLACK_BOT_TOKEN`). 첫 대화 알림은 어제 요약 숫자로, 베타 정원은 `alerts`로, 서버 시작 점검 · 공급자 오류 원인 추가

Slack 앱 봇 토큰 하나(`capsule.ops.slack.bot-token`)로 보낸다. 채널 이름은 `capsule.ops.slack.channels`(`alerts` #장애 · `safety` #안전 · `voices` #사용자-목소리 · `daily` #운영-매일 · `activity` #운영-실시간), 봇을 각 채널에 초대해 둔다. 토큰이나 채널 이름이 비면 그 채널 알림은 꺼진다. 대화 원문 · 닉네임은 보내지 않는다. 같은 알림은 쉬는 시간(키마다) 안에 다시 보내지 않는다.

| 채널 키 | 알림 | 기준 (5분 창) | 쉬는 시간 |
|---|---|---|---|
| `alerts` | 서버 오류(5xx) 비율 | 20번 이상이면서 요청의 2% 이상 (2026-12-01: 건수만 보면 규모가 커질수록 늘 울린다) | 30분 |
| `alerts` | LLM 대체 대사 비율 | 10번 이상이면서 답장의 10% 이상 | 30분 |
| `alerts` | 음성 실패 급증 (공급자 오류 · 동시 요청 자리 없음) | 10번 | 30분 |
| `alerts` | 기억 정리 밀림 (자리를 10초 못 얻어 건너뜀) | 5번 | 30분 |
| `alerts` | 서버 오류 한 건 (2026-12-01): 상태 · 메서드 · 경로(숫자는 `{id}`) · 예외 종류 · 우리 코드 위치(파일:줄). 예외 메시지는 보내지 않는다(대화 글이 섞일 수 있어서). 28 스트림 도중 오류 · 보이스 환불 실패도 | 종류(예외 + 위치)마다 처음 한 번 | 같은 종류 10분 |
| `alerts` | LLM 공급자 오류 원인 (2026-12-06): 공급자 · 원인(키 무효 401 · 403 / 잔액 부족 402 · "credit balance" / 한도 429 / 공급자 장애 5xx / 연결 실패) · 용도. 시간 초과 · 형식 오류 · 거절은 원인을 못 나눠 대체 대사 비율이 잡는다 | 공급자 · 원인마다 처음 한 번 | 30분 |
| `alerts` | 배포됨 (서버가 뜬 뒤, 커밋) + 서버 시작 점검 (2026-12-06): 쓰는 LLM 공급자마다 작은 결정 호출 한 번 ✅/❌/⚠️(가짜 공급자) · 음성 기본 공급자 | 매번 | 없음 |
| `alerts` | 베타 정원 90% · 100% (탈퇴하지 않은 가입자 / `capsule.beta.max-users`). 2026-12-06 `activity`에서 옮김: 가입이 막히는 일 | 각 한 번 | 정원 값마다 30일 |
| `activity` | 새 가입 (2026-12-01): 가입 방법 · 오늘 몇 번째 · 전체 / 정원 · 사용자 id | 매번 | 없음 |
| `safety` | 안전 위반 턴 (종류 · 연결 id · 사용자 id) | 매번 | 같은 연결 10분 |
| `voices` | 답장 신고 (종류 · 메이트 · 메시지 id) | 매번 | 없음 |
| `daily` | 어제 요약 (오전 9시 KST): 가입(첫 대화: 가입 7일 안의 사용자가 처음 답장을 받은 수, 2026-12-06 알림에서 옮김) · 연결 · 답장 · 함께한 시간 · LLM 비용 · 음성 턴 | 하루 한 번 | - |
| `daily` | 오늘 LLM 비용이 기준(`daily-cost-alert-usd`)을 넘음 | 하루 한 번 | 하루 |

## 확정 필요

- Mixpanel을 켜기 전에 개인정보 처리방침에 국외 이전 · 처리 위탁(Mixpanel)을 적는다 (기획 · 법무). 토큰이 비어 있으면 서버 이벤트는 쌓지도 않는다.
- 데이터 거주지(US · EU)는 Mixpanel 프로젝트를 만들 때 정한다 (`CAPSULE_MIXPANEL_HOST`).
