<!-- 명세 원본 (ADR 0013). 고칠 때는 이 파일만 바꾸는 작은 명세 PR → 머지 뒤 spec-sync로 노션 사본에 반영. 노션 위치: docs/specs/SOURCE.md -->
# API 명세 (시연 API 최종본)

> 명세 원본. 2026-11-04 전까지는 노션이 원본이었고 이 파일은 그 사본이었다(spec-sync 7차까지). 노션은 이제 이 파일의 읽기 전용 사본이다.

| 순서 | 분류 | 메서드 | 엔드포인트 | 이름 |
|---|---|---|---|---|
| 1 | 인증 | GET | `/api/terms` | 약관 조회 |
| 2 | 인증 | POST | `/api/auth/email/verification` | 이메일 인증번호 요청 |
| 3 | 인증 | POST | `/api/auth/email/verification/confirm` | 이메일 인증 확인 |
| 4 | 인증 | POST | `/api/auth/email/signup` | 회원가입 |
| 5 | 인증 | POST | `/api/auth/email/login` | 이메일 로그인 |
| 6 | 인증 | POST | `/api/auth/social/KAKAO` | 카카오 로그인 · 가입 |
| 7 | 인증 | POST | `/api/auth/refresh` | 토큰 갱신 |
| 8 | 온보딩 · 홈 | GET | `/api/me` | 내 정보 조회 |
| 9 | 온보딩 · 홈 | GET | `/api/avatars` | 아바타 목록 조회 |
| 10 | 온보딩 · 홈 | PATCH | `/api/me` | 프로필 설정 |
| 11 | 온보딩 · 홈 | GET | `/api/home` | 홈 조회 |
| 12 | 온보딩 · 홈 | GET | ~~`/api/rooms/{roomId}`~~ | ~~스터디룸 상세 조회~~ (삭제, 2026-11-23) |
| 13 | 마이페이지 | POST | ~~`/api/me/memories`~~ | ~~일정 저장~~ (삭제, 2026-11-24) |
| 14 | 마이페이지 | GET | ~~`/api/me/memories`~~ | ~~내 일정 조회~~ (삭제, 2026-11-24) |
| 16 | 연결 | POST | `/api/connections` | 연결 시작 |
| 17 | 연결 | POST | `/api/connections/{connectionId}/resume` | 연결 이어하기 |
| 18 | 연결 | POST | `/api/connections/{connectionId}/events` | 상태 기록 |
| 19 | 대화 | POST | `/api/connections/{connectionId}/events/{eventId}/reaction` | 상태 반응 받기 |
| 20 | 대화 | POST | `/api/connections/{connectionId}/messages` | 메시지 전송 |
| 21 | 연결 | POST | `/api/connections/{connectionId}/heartbeat` | heartbeat |
| 22 | 연결 기록 | POST | `/api/connections/{connectionId}/end` | 연결 끊기 |
| 23 | 연결 기록 | GET | `/api/connections/{connectionId}` | 연결 기록 조회 |
| 24 | 인증 | POST | `/api/auth/logout` | 로그아웃 |
| 25 | 인증 | POST | `/api/auth/password/reset-request` | 비밀번호 재설정 메일 요청 |
| 26 | 인증 | POST | `/api/auth/password/reset` | 비밀번호 재설정 |
| 27 | 인증 | DELETE | `/api/me` | 회원 탈퇴 |
| 28 | 대화 | POST | `/api/connections/{connectionId}/messages/stream` | 메시지 전송 (스트리밍) |
| 29 | 온보딩 · 홈 | GET | `/api/me/settings` | 설정 조회 |
| 30 | 온보딩 · 홈 | PATCH | `/api/me/settings` | 설정 변경 |
| 31 | 온보딩 · 홈 | GET | `/api/mates/{mateId}` | 메이트 상세 조회 |
| 32 | 연결 | GET | `/api/mates/{mateId}/messages` | 대화방 기록 |
| 33 | 크레딧 | GET | `/api/credits` | 내 크레딧 |
| 34 | 크레딧 | GET | `/api/credits/transactions` | 크레딧 내역 |
| 35 | 크레딧 | GET | `/api/referrals/me` | 초대 현황 |
| 36 | 크레딧 | POST | `/api/referrals` | 초대 코드 입력 |
| 37 | 연결 | GET | `/api/mates/me` | 내 메이트 |
| 38 | 연결 | GET | `/api/records` | 내 기록 |
| 39 | 크레딧 | GET | `/api/referrals/{code}` | 초대 코드 확인 |
| 40 | 대화 | PUT | `/api/messages/{requestId}/rating` | 답변 평가 |
| 41 | 대화 | POST | `/api/messages/{requestId}/report` | 답변 신고 |
| 42 | 리포트 | POST | `/api/feedback` | 베타 피드백 |
| 43 | 홈 | GET | `/api/notifications` | 알림 목록 |
| 44 | 홈 | POST | `/api/notifications/read` | 알림 읽음 |
| 45 | 온보딩 | POST | `/api/beta/waitlist` | 출시 알림 신청 |
| 46 | 온보딩 · 홈 | POST | `/api/mates/{mateId}/alert` | 메이트 공개 알림 신청 |
| 47 | 대화 | POST | `/api/mates/{mateId}/conversation/reset` | 대화 초기화 |
| 48 | 온보딩 | GET | `/api/login-mates` | 로그인 화면 메이트 |
| 49 | 인증 | POST | `/api/auth/social/KAKAO/signup` | 카카오 가입 완료 |
| 50 | 연결 | GET | `/api/mates/{mateId}/episodes` | 에피소드 목록 |
| 51 | 연결 | PUT | `/api/mates/{mateId}/episode` | 에피소드 고르기 |
| 52 | 크레딧 | GET | `/api/attendance` | 출석 상태 |
| 53 | 크레딧 | POST | `/api/attendance/check-in` | 오늘 출석하기 |
| 54 | 연결 | GET | `/api/connections` | 끝난 연결 목록 |
| 55 | 대화 | DELETE | `/api/mates/{mateId}/messages/{messageId}` | 메시지 지우기 |
| 56 | 온보딩 · 홈 | GET | `/api/me/consents` | 약관 동의 내역 |
| 57 | 온보딩 · 홈 | PUT | `/api/me/consents/{code}` | 선택 약관 동의 · 철회 |

순서 15는 노션에 없음 (번호 비어 있음). 본문의 순서는 대체로 번호순이고, 49는 6 바로 뒤에 있다.

각 API의 `백엔드` · `프론트` 줄은 노션이 원본이던 때의 진행 표시라 지웠다(2026-11-28). 남은 줄의 '삭제'와 날짜는 그 API가 지워지거나 추가된 때다. 진행 상황은 `docs/product/progress-beta.md`(12/1 베타 PRD 대비)에서 본다.

## 공통 규칙 (모든 API)
- 노션: https://app.notion.com/p/40cb9a07e5928153a1a9cc534c62d0b7 (상위 페이지의 '공통 규칙' 섹션)

- 인증: `Authorization: Bearer <accessToken>`. '인증: 불필요' API는 이 헤더를 보지 않음
- 시각(`startedAt` 등)은 UTC ISO-8601 (예: `2026-11-07T05:00:02Z`). 날짜만 있는 값(`birthDate` 등)은 한국 날짜 그대로. '하루'는 한국 시간 0시(자정)에 바뀐다 (16 '하루 기준'). 단 출석 크레딧은 받은 다음 날 오전 5시에 사라진다 (33 '크레딧 규칙')
- 성공 응답 모양 (2026-11-19 결정). 본문이 있는 성공 응답은 모두 `data`로 감싼다. **각 API의 🛬 Response 표와 예시는 `data` 안의 내용**이다 (예: 1번 `terms[]` → `data.terms[]`)

```json
{ "success": true, "data": { "terms": [ ... ] } }
```

  - 본문 없는 응답(204 No Content, 202 Accepted '본문 없음')은 그대로 본문 없음 (감싸지 않음)
  - 28번 스트리밍의 이벤트 `data`(`reply` · `done`)는 감싸지 않음. `error` 이벤트만 아래 에러 모양
- 에러 응답 모양 (2026-11-03 결정, 2026-11-19 `success: false` 추가). `success`로 성공 · 실패를 나누고 `code`로 분기하며, `detail`은 보통 `{}` (409 CONNECTION_ALREADY_IN_PROGRESS는 `detail.connectionId`). `message`는 지금 `code`와 같은 값 (화면용 한국어 문구는 확정 필요)

```json
{ "success": false, "code": "CONNECTION_ENDED", "message": "CONNECTION_ENDED", "detail": {} }
```

> 2026-11-19: 성공 응답을 `{success, data}`로 감싸고 에러 응답에 `success: false` 추가 (공통 응답 처리)

> 2026-11-23 (12/1 베타 3단계): **공부 세션 → 연결**. 경로 `/api/sessions` → `/api/connections`, `sessionId` → `connectionId`, 에러 코드 `SESSION_*` → `CONNECTION_*`. 스터디룸이 없어져 12 룸 상세를 지우고, 공부 시작은 메이트(`mateId`)로 한다. 시간 칸 · 이벤트 종류 · 응답 모양의 나머지는 다음 단계(연결 새 기능)에서 바꾼다

| 상태 | code | 언제 |
| --- | --- | --- |
| 400 | INVALID_REQUEST | JSON 형식이나 타입이 틀림 (예: 숫자 자리에 `"abc"`. 숫자 모양 문자열 `"50"`은 숫자로 받음). 각 API의 검증 코드보다 먼저 걸림 |
| 401 | UNAUTHORIZED | 토큰 없이 인증 필요 API 호출 |
| 401 | AUTH_TOKEN_EXPIRED | 토큰이 만료됐거나 잘못됨 → '토큰 갱신' 후 다시 요청 |
| 404 | NOT_FOUND | 없는 경로 (토큰이 있을 때. 토큰 없이 부르면 401 UNAUTHORIZED가 먼저) |
| 405 | METHOD_NOT_ALLOWED | 경로는 있지만 메서드가 틀림 (404와 같이 토큰이 있을 때) |
| 413 | PAYLOAD_TOO_LARGE | 요청 본문이 64KB를 넘음 (`/internal/**` 말고 전부. 2026-12-02: 경로를 디코딩해서 본다, 옛 `/api/**`는 `/%61pi/…`로 빠졌다. 지금 가장 긴 요청도 수 KB라 정상 화면에서는 나지 않음) |
| 500 | INTERNAL_ERROR | 서버 오류 |

- 허용한 프론트 주소(CORS) 밖의 `Origin`으로 온 `/api/**` 요청은 컨트롤러 전에 **403 (본문 `Invalid CORS request`, 위 에러 모양 아님)**. 브라우저가 다른 사이트에서 사용자 쿠키(리프레시 토큰)를 싣고 부르는 것을 막는 자리라 프론트 화면에서는 나지 않음. `Origin`이 없는 요청(브라우저 밖 도구)은 해당 없음
- 접속 주소(로그인 · 메일 · 초대 코드 · 출시 알림 · 로그인 화면 메이트의 횟수 제한 기준): 프론트 프록시(서버)가 부를 때는 `X-Capsule-Proxy-Secret`(백엔드와 나눈 비밀)과 `X-Capsule-Client-Ip`(사용자 IP 하나)를 붙인다. 비밀이 맞고 IP 하나의 모양이면 그 IP, 아니면 Railway 엣지가 붙인 X-Forwarded-For 맨 오른쪽, 그것도 없으면 연결 주소. 사용자 IP는 실행 환경의 플랫폼 헤더 하나에서만 꺼낸다(Vercel `x-vercel-forwarded-for`, Cloudflare Worker `cf-connecting-ip`). 다른 플랫폼의 헤더는 사용자가 꾸밀 수 있다. 비밀은 비공개 채널로 나누고 백엔드는 `CAPSULE_PROXY_SECRET`, 프론트는 `BACKEND_PROXY_SECRET`. 브라우저에서 직접 부를 때는 두 헤더를 붙이지 않는다

> 2026-12-02 (프론트 협의): 접속 주소 헤더 추가. 프론트가 프록시를 거쳐 부르면 백엔드에는 프록시 주소만 보여, 주소당 횟수 제한이 사용자 전체 공용이었다 (ADR 0052 '남은 일')

> 2026-12-01 (보안 리뷰): 413 PAYLOAD_TOO_LARGE 추가 (지금까지는 본문 크기 상한이 없어 아주 큰 JSON을 보내면 서버 메모리를 썼다). CORS 403은 원래 동작을 적은 것

## 1. GET /api/terms — 약관 조회
- 분류: 인증
- 설명: 회원가입 화면에 띄울 약관 최신 버전 (필수 3종 + 선택 1종, 2026-11-29)
- 와이어프레임: H01 회원가입 약관 체크
- 노션: https://app.notion.com/p/abcb9a07e59282988185012651220aa9

#### 설명

회원가입 화면에 띄울 약관의 최신 버전을 가져옵니다. 가입할 때 여기서 받은 `termVersionId`로 동의를 보냅니다.

#### 와이어프레임 대조

| 화면 요소 | 이 API가 하는 일 |
| --- | --- |
| H01 회원가입 '[필수] 이용약관' · '[필수] 개인정보 처리방침' · '[필수] 개인정보 수집 및 이용 동의' · '[선택] 마케팅 정보 수신 동의' 체크 | 약관 이름 · 필수 여부 · 버전 id |
| H01 '전문 보기' | `content` (본문을 그대로 표시, 마크다운) |

> 2026-11-29: 실제 약관 본문(노션 '약관처리')을 넣음. 필수 3종(`SERVICE` · `PRIVACY` · `PRIVACY_COLLECTION`) + 선택 1종(`MARKETING`). 가입(4 · 49)은 필수 3종을 모두 최신 버전으로 동의해야 함, 선택은 동의한 것만 기록. 본문에 운영 주체 · 시행일 · 문의처 · 수탁업체 등 `[…]` 자리 표시가 남아 있음 (확정 필요, 확정되면 새 버전으로)

- 테이블: `terms`, `term_versions` · 인증: 불필요

#### [GET] /api/terms

#### 🛬 Response

| 이름 | 타입 | 설명 |
| --- | --- | --- |
| terms[].termVersionId | Long | 동의할 때 보낼 id |
| terms[].code | String | SERVICE(이용약관) / PRIVACY(개인정보 처리방침) / PRIVACY_COLLECTION(개인정보 수집 및 이용 동의) / MARKETING(마케팅 정보 수신, 선택) |
| terms[].name | String | 화면 표시 이름 |
| terms[].required | Boolean | 필수 여부 |
| terms[].content | String | 약관 전문 (`term_versions.content`). 별도 링크 없음 |

```json
{
  "terms": [
    { "termVersionId": 1, "code": "SERVICE", "name": "서비스 이용약관", "required": true, "content": "# 캡슐(CAPSULE) 서비스 이용약관 ..." },
    { "termVersionId": 2, "code": "PRIVACY", "name": "개인정보 처리방침", "required": true, "content": "# 캡슐(CAPSULE) 개인정보처리방침 ..." },
    { "termVersionId": 3, "code": "PRIVACY_COLLECTION", "name": "개인정보 수집 및 이용 동의", "required": true, "content": "..." },
    { "termVersionId": 4, "code": "MARKETING", "name": "마케팅 정보 수신 동의", "required": false, "content": "..." }
  ]
}
```

> ✅ **200 OK**

## 2. POST /api/auth/email/verification — 이메일 인증번호 요청
- 분류: 인증
- 설명: 가입할 이메일로 6자리 인증번호 발송 (5분 유효)
- 와이어프레임: H01 회원가입 이메일 (인증 칸 추가 필요)
- 노션: https://app.notion.com/p/9e7b9a07e5928202a0a681439fa8dd19

#### 설명

가입할 이메일로 6자리 인증번호를 보냅니다. DB 설계가 '인증을 먼저 하고 가입'이라 가입 전에 거칩니다. 인증번호는 Redis에 5분 보관합니다.

#### 와이어프레임 대조

| 화면 요소 | 이 API가 하는 일 |
| --- | --- |
| H01 회원가입 '이메일' 입력 | 이 이메일로 인증번호 발송 |

> ⚠️ 현재 와이어프레임 회원가입 화면에는 **'인증번호 보내기' 버튼과 인증번호 입력 칸이 없음**. DB 설계(인증 먼저 → 가입)를 따르려면 이메일 아래에 추가 필요

- 저장: Redis · 인증: 불필요

#### [POST] /api/auth/email/verification

#### 🛫 Request

| 이름 | 타입 | 필수 | 설명 |
| --- | --- | --- | --- |
| email | String | O | 가입할 이메일 (서버가 소문자로 바꿈) |

```json
{ "email": "name@example.com" }
```

#### 🛬 Response

| 이름 | 타입 | 설명 |
| --- | --- | --- |
| expiresInSeconds | Integer | 인증번호 유효시간 (300) |

> ✅ **202 Accepted**

> ❌ **400** INVALID_EMAIL · **409** EMAIL_ALREADY_USED · **429** TOO_MANY_REQUESTS (아래 '요청 제한')

#### 요청 제한

보안 기본값 (메일 폭탄 · 발송 비용 · 인증번호 맞히기 방지). 넘으면 429 TOO_MANY_REQUESTS.

- 같은 이메일: 1분에 1번, 24시간에 10번
- 같은 접속 주소: 인증번호 · 비밀번호 재설정 메일(25)을 합쳐 1시간에 20번. 접속 주소는 프록시가 붙인 보낸 쪽 주소(X-Forwarded-For)
- 그 이메일이 24시간 안에 인증번호를 15번 틀렸으면(3) 그 24시간이 지날 때까지

> 2026-12-01: 같은 이메일 24시간 한도 · 접속 주소 한도 · 틀린 횟수 누적 차단 추가 (보안 리뷰). 지금까지는 같은 이메일 1분 1번뿐이라 이메일을 바꿔 가며 메일을 무제한 보낼 수 있었고, 번호를 새로 받으면 틀린 횟수가 0으로 돌아갔다

## 3. POST /api/auth/email/verification/confirm — 이메일 인증 확인
- 분류: 인증
- 설명: 인증번호 확인 → 가입용 토큰 발급
- 와이어프레임: H01 회원가입 (인증번호 칸 추가 필요)
- 노션: https://app.notion.com/p/64eb9a07e59283f496a581e09d92a08e

#### 설명

입력한 인증번호를 확인하고, 가입에 쓸 `verificationToken`(10분)을 돌려줍니다.

#### 와이어프레임 대조

| 화면 요소 | 이 API가 하는 일 |
| --- | --- |
| (추가 필요) 인증번호 입력 칸 | 번호 확인 → 가입 토큰 |

- 저장: Redis · 인증: 불필요

#### [POST] /api/auth/email/verification/confirm

#### 🛫 Request

| 이름 | 타입 | 필수 | 설명 |
| --- | --- | --- | --- |
| email | String | O | 인증번호를 받은 이메일 |
| code | String | O | 6자리 |

```json
{ "email": "name@example.com", "code": "483920" }
```

#### 🛬 Response

| 이름 | 타입 | 설명 |
| --- | --- | --- |
| verificationToken | String | 가입 요청에 넣을 토큰 (10분) |

> ✅ **200 OK**

> ❌ **400** INVALID_CODE (`detail.remainingAttempts` = 남은 시도 횟수, SCR-51 '(2/5)') · CODE_EXPIRED · **429** TOO_MANY_ATTEMPTS (한 번호를 5회 틀리면 번호 폐기. 같은 이메일로 24시간 안에 15회 틀리면 그 24시간이 지날 때까지 확인 · 새 번호 요청(2) 모두 막힘)

> 2026-12-01: 같은 이메일 24시간 15회 누적 차단 추가 (보안 리뷰). 번호를 새로 받아도 틀린 횟수가 이어진다

> 2026-11-24 (화면 대조): INVALID_CODE에 `detail.remainingAttempts` 추가

## 4. POST /api/auth/email/signup — 회원가입
- 분류: 인증
- 설명: 이메일 · 비밀번호 · 닉네임 · 약관 동의로 가입, 바로 로그인 토큰 발급
- 와이어프레임: H01 회원가입 폼
- 노션: https://app.notion.com/p/2dbb9a07e592820aa64601d3e4aa71aa

#### 설명

이메일 · 비밀번호 · 닉네임 · 약관 동의로 가입하고 바로 로그인 토큰을 발급합니다. 닉네임은 가입할 때 받습니다.

#### 와이어프레임 대조

| 화면 요소 | 이 API가 하는 일 |
| --- | --- |
| H01 '이메일' | `verificationToken` 안에 들어 있음 |
| H01 '비밀번호' (8자 이상) | `password` |
| H01 '비밀번호 확인' | 프론트에서만 일치 검사, 서버로 안 보냄 |
| H01 '닉네임' (추가 필요) | `nickname` |
| H01 [필수] 약관 2개 | `agreedTermVersionIds` |
| H01 '회원가입' 버튼 | 가입 → H02로 |

- 테이블: `users` (email, bcrypt 해시, nickname), `user_terms` · 인증: 불필요

#### [POST] /api/auth/email/signup

#### 🛫 Request

| 이름 | 타입 | 필수 | 설명 |
| --- | --- | --- | --- |
| verificationToken | String | O | 이메일 인증 확인에서 받은 토큰 |
| password | String | O | 8자 이상, 72바이트 이하 (bcrypt 한계. 영문·숫자 72자, 한글 약 24자). 벗어나면 INVALID_PASSWORD |
| nickname | String | O | 1~20자 (프로필 설정과 같은 규칙) |
| agreedTermVersionIds | Array | O | 필수 약관이 빠지면 가입 불가 |
| birthDate | String | O | `YYYY-MM-DD`. 만 14세 미만이면 UNDER_14, 형식이 틀리거나 미래 날짜면 INVALID_BIRTH_DATE |
| deviceHash | String | O | 프론트가 만든 기기 값 (1~64자). `signup_devices`에 저장 (친구 초대 부정 방지용) |

```json
{ "verificationToken": "vt_9f2...", "password": "capsule1234", "nickname": "승희", "agreedTermVersionIds": [3, 4], "birthDate": "2001-04-10", "deviceHash": "d1f0..." }
```

> 2026-11-23 (12/1 베타): `birthDate` · `deviceHash` 추가, 만 14세 미만 거부, 베타 정원 초과 시 403 BETA_FULL. 가입할 때 내 초대 코드(`users.referral_code`)를 만든다

#### 🛬 Response

| 이름 | 타입 | 설명 |
| --- | --- | --- |
| accessToken | String | 액세스 토큰 (30분). 리프레시 토큰은 HttpOnly 쿠키 |
| userId | Long | 사용자 id |
| onboardingRequired | Boolean | 가입 직후는 항상 true → H02 |

```json
{ "accessToken": "eyJ...", "userId": 7, "onboardingRequired": true }
```

> ✅ **201 Created**

> ❌ **400** INVALID_PASSWORD · INVALID_NICKNAME · TERMS_REQUIRED · VERIFICATION_EXPIRED · UNDER_14 · INVALID_BIRTH_DATE · **403** BETA_FULL · **409** EMAIL_ALREADY_USED

- 나이는 한국 날짜 기준 만 나이. 만 14세 생일 당일부터 가입 가능
- 베타 정원: 탈퇴하지 않은 가입자 수가 운영 설정 `betaMaxUsers`(기본 100) 이상이면 403 BETA_FULL. 탈퇴한 사람을 정원에서 뺄지는 확정 필요

> ⚠️ 닉네임은 가입할 때 받기로 함 (2026-11-03 결정, DB `users.nickname` NOT NULL 유지). 현재 H01 회원가입 화면에 닉네임 칸 추가 필요

## 5. POST /api/auth/email/login — 이메일 로그인
- 분류: 인증
- 설명: 이메일 · 비밀번호 로그인
- 와이어프레임: H01 로그인 폼
- 노션: https://app.notion.com/p/d28b9a07e59282de843a0113489d74c2

#### 설명

이메일 · 비밀번호로 로그인합니다. 카카오는 '카카오 로그인 · 가입' API를 따로 씁니다.

#### 와이어프레임 대조

| 화면 요소 | 이 API가 하는 일 |
| --- | --- |
| H01 '이메일' · '비밀번호' · '로그인' | 로그인 |
| H01 '카카오로 계속하기' | '카카오 로그인 · 가입' API |
| H01 '가입 없이 둘러보기' | 시연 제외 (목업) |

- 테이블: `users` · 저장: 리프레시 토큰은 Redis · 인증: 불필요

#### [POST] /api/auth/email/login

#### 🛫 Request

| 이름 | 타입 | 필수 | 설명 |
| --- | --- | --- | --- |
| email | String | O | 가입한 이메일 |
| password | String | O | 비밀번호 |

```json
{ "email": "name@example.com", "password": "capsule1234" }
```

#### 🛬 Response

| 이름 | 타입 | 설명 |
| --- | --- | --- |
| accessToken | String | 액세스 토큰 (30분). 리프레시 토큰은 HttpOnly 쿠키 |
| userId | Long | 사용자 id |
| onboardingRequired | Boolean | 아바타 설정 전이면 true → H02, 아니면 H03 |

```json
{ "accessToken": "eyJ...", "userId": 7, "onboardingRequired": false }
```

> ✅ **200 OK**

> ❌ **401** INVALID_CREDENTIALS (무엇이 틀렸는지는 알려주지 않음) · **429** LOGIN_LOCKED (아래 '잠금') · **429** TOO_MANY_REQUESTS (같은 접속 주소에서 1분에 20번 넘게 로그인 시도)

#### 잠금 · 요청 제한

- 같은 이메일을 같은 접속 주소에서 5회 틀리면 그 주소에서만 10분 잠금 (LOGIN_LOCKED). 다른 주소(다른 기기 · 네트워크)의 그 사람은 계속 로그인할 수 있다
- 같은 이메일을 여러 접속 주소에서 합쳐 1시간에 30회 틀리면 그 이메일 10분 잠금 (LOGIN_LOCKED, 어느 주소든)
- 같은 접속 주소의 로그인 시도는 1분에 20번까지 (맞든 틀리든, 넘으면 TOO_MANY_REQUESTS)
- 로그인에 성공하면 그 이메일의 틀린 횟수를 지운다. 비밀번호 재설정(26)도 잠금을 푼다
- 없는 이메일 · 비밀번호 없는 계정도 비밀번호 비교와 같은 시간이 걸리게 한다 (응답 시간으로 가입 여부를 알 수 없게)
- 접속 주소는 프록시가 붙인 보낸 쪽 주소(X-Forwarded-For)

> 2026-12-01 (보안 리뷰): 잠금을 이메일 하나 → (이메일, 접속 주소)로. 지금까지는 남의 이메일로 5번 틀리면 그 사람이 어디서도 로그인하지 못했다. 여러 주소에서 나눠 맞혀 보는 것은 이메일 1시간 30회로 막고, 이메일을 바꿔 가며 맞혀 보는 것은 접속 주소 1분 20번으로 막는다

> 2026-11-23: 잠금 5분 → 10분 (피그마 WF K SCR-51 AU-1, 초안 값)

## 6. POST /api/auth/social/KAKAO — 카카오 로그인 · 가입
- 분류: 인증
- 설명: 카카오 인가 코드로 로그인, 처음이면 가입까지 (소셜은 카카오만)
- 와이어프레임: H01 카카오로 계속하기
- 노션: https://app.notion.com/p/eafb9a07e59282c19d5d012f95549d8a

#### 설명

카카오 인가 코드로 로그인합니다. 이미 가입한 사용자면 바로 로그인합니다. 처음 온 사용자면 **계정을 만들지 않고** 1회용 가입 토큰을 돌려주고(403 KAKAO_SIGNUP_REQUIRED), 프론트가 약관 동의 화면을 보여 준 뒤 49번(카카오 가입 완료)으로 가입을 끝냅니다. 가입 직후엔 H02(아바타)로 보냅니다. 닉네임은 카카오 닉네임을 쓰고 H14 프로필에서 바꿀 수 있습니다. 소셜 로그인은 카카오만 지원합니다.

> 2026-11-26: 카카오 가입도 약관 동의를 받음. 인가 코드는 한 번만 쓸 수 있어서 두 단계로 나눔: 6이 새 사용자면 가입 토큰(10분, 1회용) → 49로 약관 동의와 함께 가입. 지금까지의 '카카오로 가입하면 최신 필수 약관에 자동 동의로 기록'은 없앰

#### 와이어프레임 대조

| 화면 요소 | 이 API가 하는 일 |
| --- | --- |
| H01 '카카오로 계속하기' | 카카오 로그인 화면으로 이동 → 돌아온 인가 코드로 이 API 호출 |
| 로그인 후 분기 | `onboardingRequired`면 H02, 아니면 H03 |
| 새 사용자 (403 KAKAO_SIGNUP_REQUIRED) | 약관 동의 화면 → 49 카카오 가입 완료 |

> 2026-11-05: 카카오 로그인 요청에서 약관 동의(`agreedTermVersionIds`, 400 TERMS_REQUIRED) 제거. 가입하면 최신 필수 약관 동의로 기록 → 2026-11-26에 49로 다시 받음

- 테이블: `users`(이메일 · 비밀번호 NULL), `user_social_accounts`(provider · provider_user_id), `user_terms` · 인증: 불필요

#### [POST] /api/auth/social/KAKAO

#### 🛫 Request

| 이름 | 타입 | 필수 | 설명 |
| --- | --- | --- | --- |
| code | String | O | 카카오가 리다이렉트로 준 인가 코드 |
| redirectUri | String | O | 카카오 앱에 등록한 리다이렉트 주소 |
| deviceHash | String | O | 프론트가 만든 기기 값 (1~64자). 저장은 49에서 가입할 때 |

```json
{ "code": "Kx8...", "redirectUri": "https://capsule.app/oauth/kakao", "deviceHash": "d1f0..." }
```

> 2026-11-23 (12/1 베타): `deviceHash` 추가, 새 가입이면 정원 확인(403 BETA_FULL). 생년월일은 카카오에서 받지 않고 온보딩(10번 프로필 설정)에서 받음 → 생년월일이 없으면 `onboardingRequired = true`

#### 🛬 Response

| 이름 | 타입 | 설명 |
| --- | --- | --- |
| accessToken | String | 액세스 토큰 (30분). 리프레시 토큰은 HttpOnly 쿠키 |
| userId | Long | 사용자 id |
| isNewUser | Boolean | 이번에 가입했는지. 6은 늘 false (가입은 49) |
| onboardingRequired | Boolean | 아바타 **또는** 생년월일이 없으면 true → H02 |

```json
{ "accessToken": "eyJ...", "userId": 8, "isNewUser": false, "onboardingRequired": false }
```

> ✅ **200 OK** (이미 가입한 사용자)

> ❌ **400** INVALID_REQUEST (`deviceHash` 없음) · **401** SOCIAL_AUTH_FAILED (인가 코드 만료 · 오류. 카카오 서버 장애는 로그인 실패가 아니라 **500** INTERNAL_ERROR: 장애로 알리려고, 2026-12-01 확인) · **403** KAKAO_SIGNUP_REQUIRED (새 사용자, 아래) · **403** BETA_FULL (새 사용자인데 정원이 참. 이미 가입한 사람은 로그인됨)

새 사용자 (2026-11-26):

```json
{ "success": false, "code": "KAKAO_SIGNUP_REQUIRED", "message": "...", "detail": { "signupToken": "kst_...", "expiresInSeconds": 600 } }
```

- `signupToken`: 카카오 회원번호 · 닉네임을 서버에 맡겨 둔 1회용 토큰 (10분). 이 값으로 49를 부름. 토큰에 카카오 정보가 들어 있지 않음 (서버에만 있음)
- 이때 계정은 아직 없음. 동의 화면에서 나가면 아무것도 남지 않음

#### 서버가 하는 일

1. 인가 코드를 카카오에 보내 카카오 회원번호와 닉네임을 받음
2. `user_social_accounts`에서 (KAKAO, 회원번호) 조회
3. 있으면 그 사용자로 로그인
4. 없으면 정원을 확인(꽉 찼으면 403 BETA_FULL)하고, 카카오 회원번호 · 닉네임을 10분짜리 1회용 가입 토큰에 맡긴 뒤 403 KAKAO_SIGNUP_REQUIRED. 계정은 만들지 않음 (가입은 49)
5. 이메일이 같아도 이메일 가입 계정과 자동으로 합치지 않음 (다른 계정으로 취급)

#### 프론트 참고

- 새 사용자면 약관 동의 화면(이메일 가입과 같은 약관, 1번 약관 조회)을 보여 주고 49로 가입을 끝냄. 토큰이 만료되면(401 SIGNUP_TOKEN_EXPIRED) 카카오 로그인부터 다시
- **시연은 공용 기기**라, 로그아웃할 때 카카오 계정 로그아웃까지 같이 해야 다음 체험자가 이전 사람 계정으로 자동 로그인되지 않음
- 카카오 디벨로퍼스에 시연 도메인의 리다이렉트 URI를 미리 등록해야 함
- 카카오 디벨로퍼스 동의 항목에서 '닉네임'(profile_nickname)을 **필수 동의**로 설정해야 함 (가입 닉네임으로 씀)

## 49. POST /api/auth/social/KAKAO/signup — 카카오 가입 완료
- 분류: 인증
- 설명: 6이 준 가입 토큰 + 약관 동의로 카카오 가입을 끝냄 (2026-11-26)
- 와이어프레임: 카카오 새 사용자 약관 동의 화면

#### 설명

6에서 새 사용자로 판정되면(403 KAKAO_SIGNUP_REQUIRED) 프론트가 약관 동의를 받은 뒤 이 API로 가입합니다. 계정 생성과 약관 동의 기록을 한 번에 저장하고, 6의 로그인 응답과 같은 응답(`isNewUser: true`)을 줍니다. 생년월일 · 아바타는 지금처럼 온보딩(10)에서 받습니다.

- 테이블: `users`, `user_social_accounts`, `user_terms`, `signup_devices` · 인증: 불필요

#### [POST] /api/auth/social/KAKAO/signup

#### 🛫 Request

| 이름 | 타입 | 필수 | 설명 |
| --- | --- | --- | --- |
| signupToken | String | O | 6의 `detail.signupToken` |
| agreedTermVersionIds | Array | O | 동의한 약관 버전 id (1번 응답의 `termVersionId`). 필수 약관은 모두, 최신 버전으로 (4번과 같은 규칙) |
| deviceHash | String | O | 프론트가 만든 기기 값 (1~64자). `signup_devices`에 저장 |

```json
{ "signupToken": "kst_...", "agreedTermVersionIds": [3, 4], "deviceHash": "d1f0..." }
```

#### 🛬 Response

6과 같음 (`isNewUser: true`, `onboardingRequired: true`). 리프레시 토큰은 HttpOnly 쿠키

```json
{ "accessToken": "eyJ...", "userId": 8, "isNewUser": true, "onboardingRequired": true }
```

> ✅ **200 OK**

> ❌ **400** INVALID_REQUEST (`deviceHash` 없음) · TERMS_REQUIRED (필수 약관이 빠졌거나 최신 버전이 아님, 4번과 같음) · **401** SIGNUP_TOKEN_EXPIRED (만료됐거나 이미 썼거나 없는 토큰) · SIGNUP_TOKEN_INVALID (토큰 모양이 아님) · **403** BETA_FULL (가입하는 순간 다시 확인)

#### 서버가 하는 일

1. 약관 동의와 정원을 먼저 확인 (틀리면 토큰을 쓰지 않음 → 고쳐서 다시 보낼 수 있음)
2. 가입 토큰을 꺼내면서 지움 (1회용. 동시에 두 번 와도 한 번만 성공)
3. 그 카카오 회원번호로 이미 가입돼 있으면(다른 탭에서 먼저 가입 등) 그 계정으로 로그인 (`isNewUser: false`)
4. `users`(+ 초대 코드, 닉네임은 6에서 받은 카카오 닉네임) + `user_social_accounts` + `user_terms`(동의한 최신 버전) + `signup_devices`를 한 트랜잭션으로 (정원은 여기서 한 번 더 확인). 닉네임 규칙은 6과 같음 (비면 '카카오 사용자', 20자까지)
5. 4에서 실패하면(그 사이 정원이 참 등) 토큰은 이미 썼으므로 6부터 다시

## 7. POST /api/auth/refresh — 토큰 갱신
- 분류: 인증
- 설명: 액세스 토큰 만료 시 재발급
- 와이어프레임: 공통
- 노션: https://app.notion.com/p/99db9a07e59283bc909301b2834f24aa

#### 설명

액세스 토큰(30분)이 만료되면 리프레시 토큰 쿠키로 새 토큰을 받습니다. 리프레시 토큰은 쓸 때마다 교체됩니다.

> 2026-12-01: 방금 교체한 리프레시 토큰이 10초 안에 다시 오면(탭 두 개 · 401을 받은 요청 둘이 동시에 갱신) 401 대신 그때 준 새 리프레시 토큰을 그대로 다시 줍니다(액세스 토큰만 새로). 새 토큰을 이미 썼거나 로그아웃했으면 401. 프론트가 갱신을 한 번만 보내지 않아도 로그아웃되지 않게.

#### 와이어프레임 대조

화면 요소 없음 (공통). 특히 연결 화면을 오래 켜 둔 동안(30분 이상)에도 토큰이 만료되므로 필수.

- 저장: Redis · 인증: 리프레시 토큰 쿠키

#### [POST] /api/auth/refresh

#### 🛬 Response

| 이름 | 타입 | 설명 |
| --- | --- | --- |
| accessToken | String | 새 액세스 토큰 |

> ✅ **200 OK**

> ❌ **401** REFRESH_TOKEN_INVALID → 로그인 화면으로

#### 프론트 참고

- 어떤 API든 401 `AUTH_TOKEN_EXPIRED`가 오면 이 API를 한 번 부르고 원래 요청을 다시 보냄
- 리프레시 토큰 쿠키: 이름 `refresh_token`, `HttpOnly`, `Path=/api/auth`, `SameSite=Lax`, 배포 환경은 `Secure`. 요청은 쿠키를 같이 보냄 (`credentials: 'include'`)
- 쓸 때마다 교체되므로 여러 탭이 동시에 갱신하면 하나만 성공하고 나머지는 401. 갱신 요청은 하나로 묶어서 보냄
- 이 API는 Authorization 헤더를 보지 않음 (만료된 액세스 토큰이 붙어 있어도 됨)

## 8. GET /api/me — 내 정보 조회
- 분류: 온보딩 · 홈
- 설명: 내 정보 + 온보딩 필요 여부 + 진행 중 연결(SCR-20 이어하기 판단)
- 와이어프레임: 로그인 직후 분기 · SCR-20
- 노션: https://app.notion.com/p/b63b9a07e5928365a77c8137046b0b34

#### 설명

##### 그럼 `GET /me` 같은 API는 원래 왜 만드나

보통은 이런 상황 때문임.

- 화면 대부분에 **공통 헤더**(닉네임 · 프로필 · 알림 · 크레딧)가 있어서, 앱이 켜질 때 한 번 받아 전역으로 들고 있으려고
- 권한 · 역할(관리자 등)에 따라 메뉴가 달라서

> 2026-11-03: 남기기로 함. 새로고침 때 어느 화면으로 보낼지 정하는 기준

항상 호출되는 API. 비정상적인 종료의 대비

한 줄로 말하면 **지금 로그인한 사람이 누구고, 어느 화면으로 보내야 하는지"를 알려주는 API**

로그인 직후 · 새로고침 때 부릅니다. 어느 화면으로 보낼지 정하는 기준입니다.

- `onboardingRequired = true` → H02 아바타 만들기
- `activeConnection`이 있음 → **SCR-20 '○○과 다시 연결할까요?'** 팝업
- 둘 다 아니면 → H03 홈

#### 와이어프레임 대조

| 화면 요소 | 이 API가 하는 일 |
| --- | --- |
| H03 헤더 오른쪽 프로필 · 닉네임 | `nickname`, `profileImage` |
| SCR-20 이어하기 팝업 '○○과 다시 연결할까요?' | `activeConnection.mateName` |

- 테이블: `users`, `avatars`, `connections` · 인증: 필요

#### [GET] /api/me

#### 🛬 Response

| 이름 | 타입 | 설명 |
| --- | --- | --- |
| userId | Long | 사용자 id |
| nickname | String | 닉네임 (가입 때 받음) |
| email | String | 이메일 |
| onboardingRequired | Boolean | 아바타 **또는** 생년월일이 없으면 true (닉네임은 가입 때 받음. 카카오 가입자와 베타 전 가입자는 온보딩에서 생년월일을 받음) |
| activeConnection | Object | 진행 중 연결 `connectionId`, `mateId`, `mateName`, `startedAt`. 없으면 null |
| profileImage | String | 프로필 이미지 = 아바타 썸네일. 아바타 설정 전이면 null |
| avatarId | Long | 고른 아바타 id (9 아바타 목록의 `id`, 10에서 보낸 값). 아바타 설정 전이면 null (2026-12-02) |
| birthDate | String | `YYYY-MM-DD`. 없으면 null |
| isMinor | Boolean | 만 19세 미만이면 true (한국 날짜 기준). 생년월일이 없으면 false |
| honorific | String | 호칭 (메이트가 나를 부르는 이름). 없으면 null → 메이트는 닉네임으로 부름 |
| aboutMe | String | 나에 대해 한 줄. 없으면 null |
| referralCode | String | 내 초대 코드 (예: `CAP-7K2Q`) |
| credits | Object | 크레딧 요약 (33의 `Credits`와 같은 모양, GNB) |
| loginType | String | `EMAIL` · `KAKAO` (계정 설정 보안 탭의 '로그인 방식', SCR-60). 2026-11-24 (화면 대조) |
| unreadNotifications | Integer | 안 읽은 알림 수 (GNB 벨 점, 43). 2026-11-24 (화면 대조) |

> 2026-11-23 (12/1 베타): `birthDate` · `isMinor` · `honorific` · `aboutMe` · `referralCode` 추가, `onboardingRequired`에 생년월일 조건 추가

> 2026-11-23 (12/1 베타 7단계): `credits` 추가. 이 조회에서 그날 출석 크레딧이 지급된다 (33 '크레딧 규칙')
>
> 2026-11-29: 이 조회에서는 출석분을 주지 않는다. 출석은 53 버튼으로 (33 '크레딧 규칙')

> 2026-12-02 (프론트 정합): `avatarId` 추가. 프론트가 이 값을 읽는데 없어서, 이 브라우저가 고른 값이나 썸네일 주소로 추측했다 (새 브라우저에서 현재 아바타가 틀리게 보임)

> 2026-11-23 (12/1 베타 3단계): `activeSession` → `activeConnection` (`roomId` · `roomName` 삭제, `characterName` → `mateName`, `mateId` 추가)

```json
{
  "userId": 7,
  "nickname": "승희",
  "email": "name@example.com",
  "onboardingRequired": false,
  "activeConnection": { "connectionId": 512, "mateId": 1, "mateName": "채린", "startedAt": "2026-11-07T05:00:02Z" },
  "profileImage" : "profile_image_url.com",
  "avatarId": 3,
  "birthDate": "2001-04-10",
  "isMinor": false,
  "honorific": "승희야",
  "aboutMe": "요즘 고양이 영상에 빠짐",
  "referralCode": "CAP-7K2Q",
  "credits": { "todayRemaining": 2500, "attendanceRemaining": 1500, "attendanceExpiresAt": "2026-12-01T20:00:00Z", "inviteBalance": 1000, "low": false, "exhausted": false }
}
```

> ✅ **200 OK**

> ❌ **401** AUTH_TOKEN_EXPIRED

## 9. GET /api/avatars — 아바타 목록 조회
- 분류: 온보딩 · 홈
- 설명: 완성형 Live2D 아바타 목록 (현재 1개)
- 와이어프레임: H02 아바타 미리보기
- 노션: https://app.notion.com/p/fecb9a07e592825eacb1010f79c810ff

#### 설명

고를 수 있는 아바타 목록입니다. **파츠 조합(헤어 · 의상 · 외모 · 배경)은 Live2D로 만들기 어려워서, 미리 만든 완성형 아바타 1개**를 내려줍니다.

#### 와이어프레임 대조

| 화면 요소 | 이 API가 하는 일 |
| --- | --- |
| H02 '나의 모습 · 아바타 미리보기' | 완성형 아바타 모델 · 썸네일 |
| H02 헤어 · 의상 · 외모 · 배경 탭, '헤어 1~8' | 목업 (API 없음) |
| H02 '카메라를 끄면 이 아바타가 보여요' (연결 중 내 캠 타일은 영상 대신 이 아바타) | 같은 모델을 연결 화면 내 캠 타일에서 씀 |

> ⚠️ 기획 (2026-11-05): 카메라를 켜도 연결 화면 내 캠 타일에는 영상 대신 아바타를 보여주고, 아바타가 사용자 동작(고개 돌림 · 하품 · 졸음 · 손 흔들기)을 따라 한다. **따라 하기는 프론트가 카메라 감지 결과로 직접** 한다 (서버 API 없음, 18 '규칙' 참고)

- 아바타 모델 조건: 얼굴 트래킹용 표준 파라미터(`ParamAngleX` · `ParamAngleY` · `ParamAngleZ` · `ParamEyeLOpen` · `ParamEyeROpen` · `ParamMouthOpenY`)가 있어야 함. 손을 따라 하려면 팔 · 손목 파라미터가 있는 모델이고 상반신에 손이 보이는 구도여야 함 (예: Live2D 공식 샘플 Haru · Chitose. 2D 모델이라 팔이 움직이는 범위는 모델이 정한 만큼). 없으면 손은 따라 하지 않음 (확정 필요)

> 2026-11-05: 공부 중 내 칸은 카메라를 켜도 아바타, 아바타가 사용자 동작을 따라 함(프론트). 아바타 모델 조건 추가

- 테이블: `avatars` → `live2d_models` · 인증: 필요

#### [GET] /api/avatars

#### 🛬 Response

| 이름 | 타입 | 설명 |
| --- | --- | --- |
| avatars[].id | Long | 아바타 id |
| avatars[].name | String | 이름 |
| avatars[].thumbnailUrl | String | 썸네일 |
| avatars[].model | Object | `format`, `modelJsonUrl`, `scale`, `offsetX`, `offsetY`, `engineUrl` · `playerUrl` · `reactionsUrl`(Aliving2D 엔진 · 플레이어 · 반응표 스크립트, CUBISM이거나 없으면 null, 2026-11-25) |
| avatars[].model.format | String | `CUBISM`(Live2D Cubism `.model3.json`) / `ALIVING2D_V2`(Aliving2D 묶음 `model.json`). 프론트가 이 값으로 렌더러를 고름 |

```json
{
  "avatars": [
    { "id": 1, "name": "기본 아바타", "thumbnailUrl": "https://cdn.../avatar1.png",
      "model": { "format": "CUBISM", "modelJsonUrl": "https://cdn.../live2d/avatar1/v1/avatar1.model3.json", "scale": 1.0, "offsetX": 0, "offsetY": 0 } }
  ]
}
```

> 2026-11-23 (12/1 베타): `model.format` 추가. 지금 아바타는 모두 `CUBISM`. 내 아바타를 Aliving2D로 바꿀지는 확정 필요

> 2026-11-24: 새로 넣는 모델의 기본 형식은 `ALIVING2D_V2`(DB 기본값). 아바타는 `CUBISM` 유지(확정), 메이트는 앞으로 Aliving2D. `ALIVING2D_V2`이면 `modelJsonUrl`은 Aliving2D 묶음의 `model.json`이고, 프론트는 Aliving2D 엔진(`engine.js` · `player.js`)으로 그린다. 표정은 `name`(반응 응답의 `expression` 값)으로 켠다

> ✅ **200 OK**

## 10. PATCH /api/me — 프로필 설정
- 분류: 온보딩 · 홈
- 설명: 아바타 저장 (온보딩 완료) · 닉네임 · 아바타 변경
- 와이어프레임: H02 이 모습으로 시작하기 · H14 프로필 저장
- 노션: https://app.notion.com/p/d08b9a07e5928331b54881fec20dc4be

#### 설명

H02에서 아바타를 저장하면 `onboardingRequired`가 false가 되고 H03 홈으로 갑니다. 닉네임은 가입 때 정해져 있어서(이메일은 가입 폼, 카카오는 카카오 닉네임) H02에서 받지 않고, 나중에 H14 프로필에서 바꿉니다. 보낸 값만 바꾸고 안 보낸 값은 그대로 둡니다.

#### 와이어프레임 대조

| 화면 요소 | 이 API가 하는 일 |
| --- | --- |
| H02 '이 모습으로 시작하기' | 완성형 아바타 저장 (`avatarId`) |
| H02 '나중에 바꿀게요' | 빈 요청 `{}` → 기본 아바타(1번)로 저장 |
| H02 '이 모습이 프로필 이미지가 돼요' | 아바타 썸네일을 프로필로 사용 |
| H14 프로필 저장 | 바꾼 것만 보냄 (`nickname` · `avatarId`) |

> ⚠️ H02에 닉네임 입력이 있다면 빼야 함 (닉네임 변경은 H14에서만)

> 2026-11-05: H02에서 닉네임을 받지 않음. `nickname` 필수 → 선택, 안 보낸 값은 유지 (`avatarId`를 안 보내도 기존 아바타 유지, 아바타가 없을 때만 기본)

- 테이블: `users` (`nickname`, `avatar_id`) · 인증: 필요

#### [PATCH] /api/me

#### 🛫 Request

| 이름 | 타입 | 필수 | 설명 |
| --- | --- | --- | --- |
| nickname | String | X | 1~20자. 없으면 그대로 (보냈는데 비었거나 20자 초과면 INVALID_NICKNAME) |
| avatarId | Long | X | 없으면 그대로. 아직 아바타가 없으면 기본 아바타 |
| birthDate | String | X | `YYYY-MM-DD`. 저장된 생년월일이 없을 때만 저장하고, 이미 있으면 무시 (한 번만). 만 14세 미만이면 UNDER_14 |
| honorific | String | X | 1~10자. 빈 문자열이면 지움. 11자 이상이면 INVALID_HONORIFIC |
| aboutMe | String | X | 0~50자. 빈 문자열이면 지움. 51자 이상이면 INVALID_ABOUT_ME (2026-11-23: 60 → 50자, 피그마 SCR-27 P-3 초안 값) |

```json
{ "avatarId": 1, "birthDate": "2001-04-10", "honorific": "승희야" }
```

> 2026-11-23 (12/1 베타): `birthDate`(온보딩에서 한 번) · `honorific` · `aboutMe` 추가

#### 🛬 Response

'내 정보 조회'와 같은 형태

> ✅ **200 OK**

> ❌ **400** INVALID_NICKNAME · AVATAR_NOT_FOUND · UNDER_14 · INVALID_BIRTH_DATE · INVALID_HONORIFIC · INVALID_ABOUT_ME

- 만 14세 미만(UNDER_14)이면 생년월일을 저장하지 않고 400만 돌려준다. 계정을 탈퇴 처리할지, 카카오 연결 해제까지 할지는 확정 필요

## 11. GET /api/home — 홈 조회
- 분류: 온보딩 · 홈
- 설명: 오늘 함께한 시간 · 이어하기 · 마지막 메이트 · 메이트 리스트
- 와이어프레임: SCR-08 첫 방문 · SCR-09 재방문
- 노션: https://app.notion.com/p/f66b9a07e592825d98d1015154dd556d

> 2026-11-23 (12/1 베타 3단계): 스터디룸 목록(`rooms`) → 메이트 리스트(`mates`) · 마지막 메이트(`lastMate`), `activeSession` → `activeConnection`. 4단계: `todayStudySeconds` → `todayPresentSeconds` · `todayConnectedSeconds` (오전 5시 기준 하루)

#### 설명

홈 화면에 필요한 것을 한 번에 가져옵니다. `lastMate`가 있으면 재방문(SCR-09 '다시 연결하기'), 없으면 첫 방문(SCR-08 '메이트 둘러보기')입니다.

#### 와이어프레임 대조

| 화면 요소 | 이 API가 하는 일 |
| --- | --- |
| SCR-09 마지막 메이트 이미지 · '다시 연결하기' | `lastMate` |
| 이어하기 팝업 | `activeConnection`이 있으면 |
| 메이트 카드 (이미지 · 이름 · 한 줄 소개 · 연령 등급 · 해시태그) | `mates[]` |
| 준비 중 카드 | `mates[].comingSoon` |

- 테이블: `connections`, `characters` · 인증: 필요

#### [GET] /api/home

#### 🛬 Response

| 이름 | 타입 | 설명 |
| --- | --- | --- |
| todayPresentSeconds | Integer | 오늘(0시 기준) 끝낸 연결의 함께한 시간 합(초). 진행 중 연결은 빠짐 |
| todayConnectedSeconds | Integer | 오늘 끝낸 연결의 연결 시간 합(초) |
| activeConnection | Object | 진행 중 연결 (내 정보 조회와 같은 형태). 없으면 null |
| lastMate | Object | 마지막으로 연결한 메이트 `id` · `name` · `illustrationUrl`. 연결한 적 없으면 null |
| mates[] | Array | 활성 메이트 (정렬 순서) `id` · `name` · `oneLiner` · `ageRating` · `hashtags` · `cardImageUrl` · `comingSoon` |

```json
{
  "todayPresentSeconds": 1500, "todayConnectedSeconds": 1920,
  "activeConnection": null,
  "lastMate": { "id": 1, "name": "채린", "illustrationUrl": "https://cdn.../chaerin/full.png" },
  "mates": [
    { "id": 1, "name": "채린", "oneLiner": "담임이 정해 준 방과 후 짝꿍", "ageRating": "ALL", "hashtags": ["쌀쌀맞음", "자존심", "속은 다정함"], "cardImageUrl": "https://cdn.../chaerin/card.png", "comingSoon": false },
    { "id": 2, "name": "준비 중", "oneLiner": null, "ageRating": "ALL", "hashtags": [], "cardImageUrl": null, "comingSoon": true }
  ]
}
```

> ✅ **200 OK**

## 12. GET /api/rooms/{roomId} — 스터디룸 상세 조회
- 분류: 온보딩 · 홈
- 설명: **삭제** (2026-11-23, 12/1 베타 3단계). 스터디룸이 없어져 31 메이트 상세가 대신한다
- 와이어프레임: (없음)
- 백엔드: 삭제
- 프론트: 삭제
- 노션: https://app.notion.com/p/f7eb9a07e59282779f7881792cb5f282

> 2026-11-23: 스터디룸(`study_rooms` · `room_backgrounds`)을 지우면서 이 API도 지움. 부르면 404 NOT_FOUND. 메이트 정보는 31, 친밀도는 친밀도 단계에서 31 · 내 메이트에 붙임

## 13. POST /api/me/memories — 일정 저장
- 분류: 마이페이지
- 설명: **삭제** (2026-11-24 (화면 대조)). 12/1 베타 화면에 일정이 없어 지움. 부르면 404 NOT_FOUND
- 백엔드: 삭제
- 프론트: 삭제

> 2026-11-24 (화면 대조): 일정 저장 · 조회(13 · 14)를 지움. `user_memories`는 남기고(이미 저장된 일정은 대화 프롬프트가 계속 읽음, 탈퇴 때 지움) 새로 쌓는 길만 막음

> 2026-11-29: 남은 일정도 대화 프롬프트(20)에 더는 넣지 않는다 (옛 공부 일정 '시험 · 목표' 정리). `user_memories`는 탈퇴 때 지우기만 한다

## 14. GET /api/me/memories — 내 일정 조회
- 분류: 마이페이지
- 설명: **삭제** (2026-11-24 (화면 대조)). 13과 같이 지움. 부르면 404 NOT_FOUND
- 백엔드: 삭제
- 프론트: 삭제

## 16. POST /api/connections — 연결 시작
- 분류: 연결
- 설명: 메이트 1명과 연결 생성 + 메이트 · 내 아바타 모델
- 와이어프레임: SCR-13 '연결하기' → 연결 화면
- 노션: https://app.notion.com/p/515b9a07e59282da86b901b17c7c86fc

> 2026-11-23 (12/1 베타 3단계): 룸 · 캐릭터 · 목표 시간 → 메이트(`mateId`) 하나. 목표 시간 · 룸 · 배경 삭제, `character` → `mate`, 모델에 `format`. 인사 · 첫 만남 · 크레딧 · 설정 · 청소년 남은 시간은 다음 단계

#### 한 줄 요약

메이트 상세의 '연결하기'로 **연결을 만듭니다**. 연결 화면을 그리는 데 필요한 메이트 · 아바타(이름 · 이미지 · Live2D 모델)를 함께 줍니다. 연결 시간 제한은 없습니다.

#### 와이어프레임 대조

| 화면 요소 | 이 API가 하는 일 |
| --- | --- |
| SCR-13 '연결하기' | 연결 생성 → 연결 화면 |
| 연결 화면 메이트 칸 | `mate` |
| 내 캠 타일 (카메라를 끄면 아바타) | `me`(닉네임) · `avatar`(Live2D 모델) |
| 통화 시간 | `startedAt`, `serverTime` |

- 테이블: `connections`, `user_character_relations`(처음 만나면 생성) · 인증: 필요

#### [POST] /api/connections

#### 🛫 Request

| 이름 | 타입 | 필수 | 설명 |
| --- | --- | --- | --- |
| mateId | Long | O | 연결할 메이트 (31 메이트 상세의 `id`) |

```json
{ "mateId": 1 }
```

#### 🛬 Response

| 이름 | 타입 | 설명 |
| --- | --- | --- |
| connectionId | Long | 연결 id |
| startedAt | String | 시작 시각 (서버) |
| mate | Object | `id`, `name`, `profileImageUrl`, `format`, `modelJsonUrl`, `scale`, `offsetX`, `offsetY`, `engineUrl` · `playerUrl` · `reactionsUrl`(Aliving2D 엔진 · 플레이어 · 반응표 스크립트, CUBISM이거나 없으면 null, 2026-11-25) |
| avatar | Object | `id`, `name`, `profileImageUrl`, `format`, `modelJsonUrl`, `scale`, `offsetX`, `offsetY`, `engineUrl` · `playerUrl` · `reactionsUrl`(Aliving2D 엔진 · 플레이어 · 반응표 스크립트, CUBISM이거나 없으면 null, 2026-11-25) |
| me | Object | `nickname`, `honorific`(메이트가 부르는 이름, 없으면 null), `profileImageUrl`(아바타 썸네일) |
| settings | Object | 29의 설정 전체 (말 걸기 빈도 · 음성 · 대화 모드 기본값 등). 연결 화면이 29를 따로 부르지 않게 (2026-11-23) |
| serverTime | String | 서버 시각 (타이머 보정) |
| firstMeet | Boolean | 이 메이트와 처음 연결이면 true (SCR-49 첫 만남) |
| relation | Object | 친밀도 `stage`(1~5) · `stageName` (상단 바, 5단계 · 2026-11-23) |
| greeting | Object | 인사 반응 `trigger`(`GREETING`) · `intensity`(null) · `line` · `expression` · `audio`. `line`은 메이트의 첫마디: 이 연결 장면의 '최초 연결 시' 미리 쓴 대사(캐릭터 설정 `character_lines` GREETING 중 그 장면이 열리는 단계 묶음, 연결마다 돌려 씀. 에피소드가 없는 메이트는 친밀도 단계 묶음). 대사가 없으면 null. 프론트는 연결 화면 말풍선에 띄운다. 19 반응 대사처럼 대화(`chat_messages`, `reaction` = `GREETING`, 숨긴 칸에 "사용자와 영상통화가 막 연결됐다" 상황 줄 · 표정)에 저장돼 이번 연결의 다음 답장(20 · 28) · 반응(19)이 메이트가 방금 인사한 것을 안다(첫 답장에서 다시 인사하지 않게, 2026-12-01). 연결마다 한 줄이라 17 이어하기가 다시 저장하지 않는다. 대화방 기록(32)에 `trigger: GREETING`으로 나온다(2026-12-01, 옛: 안 나옴). `expression`은 대사에 붙은 표정이 있으면 그 표정, 없으면 반응표의 GREETING 표정 (둘 다 없으면 null). `audio`는 null (2026-11-30) |
| minorRemainingSeconds | Integer | 만 19세 미만이면 오늘(0시 기준) 남은 연결 시간(초), 아니면 null |
| credits | Object | 상단 바 '오늘 남은 크레딧' (33의 `Credits`, 7단계 · 2026-11-23) |
| backgrounds | Array | 이 메이트의 배경 전체 `code` · `name` · `imageUrl` (정렬 순서). 프론트가 미리 받아 두고 20 · 28의 `background`가 오면 바꿈. 배경이 없는 메이트면 빈 배열 |
| background | String | 지금 배경 `code`. 에피소드에 배경이 붙은 메이트(채린 · 서도현)는 이 연결에 고정한 에피소드의 배경, 아니면 메이트 기본 배경. 배경이 없는 메이트면 null |
| episode | String | 이 연결의 장면(에피소드) 코드(`EP01`). 연결이 끝날 때까지 그대로. 에피소드가 없는 메이트면 null (2026-11-29) |
| outfit | Object | 이 장면의 의상 `code` · `name` · `imageUrl`(의상 그림, 없으면 null). 의상에 Live2D 모델이 등록돼 있으면 `mate`의 모델 칸(`format` · `modelJsonUrl` · … · `reactionsUrl`)이 그 의상 모델이다. 의상이 없는 메이트 · 장면이면 null (2026-11-29). **Aliving2D 모델(`format` `ALIVING2D_V2`)은 모델 하나 안에서 갈아입는다**: 플레이어 `player.outfits`에서 `label`이 `outfit.code`와 같은 의상을 찾아 `setOutfit(name)`, 없거나 `outfit`이 null이면 `setOutfit('default')` (2026-11-29 ADR 0041 추가) |
| intro | Object | 이 장면(세계관)의 **도입 나레이션** `text`. 이 사용자가 이 메이트의 이 장면으로 **처음 연결할 때만** 있고, 그 밖에는 null. 처음 = 이 장면으로 시작한 연결(`mate_connection_episodes`)이 이번 연결뿐일 때(서버 기준이라 기기를 바꿔도 같다. 시작했다가 바로 취소한 연결도 한 번 본 것으로 셈). 다 열린 뒤 옛 장면을 나중에 처음 골라도 그 장면은 처음이라 나온다. 프론트는 첫마디(`greeting.line`) 전에 검은 화면에 문단(`\n\n`)마다 타이핑으로 보여 준다. 음성 없음. 문구는 캐릭터 설정 `characters/<code>/screen.yml`의 에피소드별 `intro`(PM 문서 「세계관 도입부 나레이션」, 아직 PM 확인 전 초안. 2026-12-05: 파일 분리 ADR 0059로 경로만 바뀜). 에피소드가 없는 메이트 · 문구가 없는 장면이면 null. 47 대화 초기화를 해도 다시 나오지 않는다(장면 연결 기록은 남음). `firstMeet`과 기준이 다르다(`firstMeet`은 취소한 연결을 안 셈. 확정 필요: PM). 20 · 28 · 32의 `narration`(답장마다 붙는 지문)과는 별개 (2026-12-03) |

> 2026-12-03: `intro` 추가 (프론트 요청 '세계관 도입 나레이션', PM 기획 추가분). 17 이어하기에는 없다(이미 시작한 연결)

> 2026-12-01: 첫마디(`greeting.line`)를 대화에 저장한다는 것을 적음 (ADR 0053에서 코드가 먼저 바뀜. 32에 안 나오는 것은 그대로)

> 2026-11-30: `greeting.line`에 메이트 첫마디(그 장면의 '최초 연결 시' 미리 쓴 대사)를 넣음 (옛: 늘 null이라 연결해도 메이트가 먼저 말하지 않았음)

> 2026-11-29 (에피소드 배경 · 의상, ADR 0041): 장면(에피소드)을 연결 시작에서 정한다(옛: 처음 말할 때). 에피소드에 배경이 붙어 있으면 `background`가 그 배경이고, 연결이 끝날 때까지 바뀌지 않는다(20 '배경'). 의상도 장면을 따라 `outfit`으로, 의상 모델이 있으면 `mate` 모델이 바뀐다. 장면 · 배경 · 의상은 다음 연결에서 바뀐다(친밀도가 올랐거나 51로 골랐으면)

> 2026-11-23 (메이트 배경, ADR 0032): `backgrounds` · `background` 추가. 배경은 대화 흐름에 따라 서버가 바꾼다 (20 '배경')

> 2026-11-23 (12/1 베타 4단계): `firstMeet` · `greeting` · `minorRemainingSeconds` 추가. 만 19세 미만이 오늘 3시간을 다 쓰면 403 MINOR_DAILY_LIMIT

> 2026-11-23: `me.honorific` · `settings` 추가 (노션 API 명세서 C1)

```json
{
  "connectionId": 512,
  "startedAt": "2026-11-07T05:00:02Z",
  "mate": { "id": 1, "name": "채린", "profileImageUrl": "https://cdn.../chaerin.png", "format": "CUBISM", "modelJsonUrl": "https://cdn.../chaerin/v3/chaerin.model3.json", "scale": 1.0, "offsetX": 0, "offsetY": 12 },
  "avatar": { "id": 1, "name": "기본 아바타", "profileImageUrl": "https://cdn.../avatar1.png", "format": "CUBISM", "modelJsonUrl": "https://cdn.../haru/v1/Haru.model3.json", "scale": 1.0, "offsetX": 0, "offsetY": 0 },
  "me": { "nickname": "승희", "profileImageUrl": "https://cdn.../avatar1.png" },
  "serverTime": "2026-11-07T05:00:02Z",
  "firstMeet": false,
  "relation": { "stage": 3, "stageName": "친구" },
  "greeting": { "trigger": "GREETING", "intensity": null, "line": "…왔냐. 늦었잖아. 빨리 앉기나 해.", "expression": null, "audio": null },
  "minorRemainingSeconds": null,
  "credits": { "todayRemaining": 1320, "attendanceRemaining": 1320, "attendanceExpiresAt": "2026-11-07T20:00:00Z", "inviteBalance": 0, "low": false, "exhausted": false },
  "backgrounds": [
    { "code": "classroom_day", "name": "낮 교실", "imageUrl": "https://cdn.../chaerin/v1/bg/classroom_day.png" },
    { "code": "cafe", "name": "카페", "imageUrl": "https://cdn.../chaerin/v1/bg/cafe.png" }
  ],
  "background": "classroom_day",
  "episode": "EP01",
  "outfit": { "code": "school_uniform", "name": "기본 교복", "imageUrl": "https://cdn.../chaerin/outfit/v1/ep01.webp" },
  "intro": { "text": "종례가 끝난 지 한 시간째. 의자가 전부 책상 위로 올라간 교실에, 노을만 비스듬히 들어와 앉아 있다.\n\n창가 맨 끝에서 강채린이 잠금쇠와 씨름하고 있다. …" }
}
```

> ✅ **201 Created**

> ❌ **403** ONBOARDING_REQUIRED · MINOR_DAILY_LIMIT (만 19세 미만, 오늘 3시간 다 씀) · **404** MATE_NOT_FOUND (없거나 비활성) · **409** MATE_COMING_SOON (준비 중 메이트) · CONNECTION_ALREADY_IN_PROGRESS (`detail.connectionId`, 연타로 동시에 두 번 보내도 나중 것은 409) → 이어하기 팝업

#### 이 API 다음에 할 일

1. 카메라가 켜져 얼굴이 보이면 '상태 기록'으로 `PRESENT` 1건
2. 1분마다 heartbeat 시작 (청소년이면 `minorRemainingSeconds`가 0이 될 때 `MINOR_LIMIT`로 끊기)

#### 하루 기준 · 청소년 3시간

- 하루는 한국 시간 0시(자정)에 바뀐다 (오늘 = 0시부터 다음 날 0시 전까지). 홈의 오늘 시간 · 청소년 3시간 · 내 기록(38) · 친밀도 하루 한도(22) · 베타 평가(42) · 출석(52 · 53)에 같은 기준
- 예외: 출석 크레딧이 사라지는 시각만 받은 다음 날 오전 5시 (33 '크레딧 규칙')

> 2026-12-01: 하루가 바뀌는 시각을 오전 5시 → 0시로 (성욱). 출석 크레딧 소멸은 다음 날 오전 5시 그대로
- 청소년 남은 시간 = 3시간 − (오늘 끝난 연결의 연결 시간 합 + 진행 중 연결의 마지막 heartbeat 연결 시간)

## 17. POST /api/connections/{connectionId}/resume — 연결 이어하기
- 분류: 연결
- 설명: 비정상으로 나간 연결(탭 닫힘 · 새로고침 · 네트워크 끊김) 이어서 연결하기. 마지막 heartbeat 값부터
- 와이어프레임: SCR-20 이어하기 팝업 '○○과 다시 연결할까요?'
- 노션: https://app.notion.com/p/93ab9a07e59283a19ef981931ec863cf

#### 한 줄 요약

비정상으로 나갔던 연결(탭 닫힘 · 새로고침 · 브라우저 종료 · 네트워크 끊김)을 **이어서 연결**합니다. 마지막 heartbeat 값을 돌려주고 프론트는 타이머를 거기서부터 잇습니다. 끊긴 동안은 시간에 들어가지 않습니다.

> 2026-11-23 (12/1 베타 4단계): 쉬는 시간이 없어져 서버가 BREAK · FOCUS 이벤트를 넣지 않음. 응답 `studySeconds` · `breakSeconds` → 마지막 heartbeat 값 `connectedSeconds` · `presentSeconds` · `cameraOnSeconds` · `pipSeconds`

#### 와이어프레임 대조

| 화면 요소 | 이 API가 하는 일 |
| --- | --- |
| SCR-20 '○○과 다시 연결할까요?' | 내 정보 · 홈 조회의 `activeConnection`이 있으면 팝업 |
| SCR-20 '다시 연결하기' | 이 API → 연결 화면으로 복귀 |
| SCR-20 '닫기' | 호출 안 함. 연결은 그대로 남음 |
| 홈 '다시 연결하기'(진행 중 연결이 있을 때) | 이 API |

- 테이블: `connections`, `connection_events` · 인증: 필요

#### [POST] /api/connections/{connectionId}/resume

#### 🛬 Response

| 이름 | 타입 | 설명 |
| --- | --- | --- |
| connectionId · mate · avatar · me · serverTime · minorRemainingSeconds |  | '연결 시작' 응답과 같음 (`startedAt` · `firstMeet` · `greeting`은 없음) |
| connectedSeconds · presentSeconds · cameraOnSeconds · pipSeconds | Integer | 마지막 heartbeat 값 (받은 적 없으면 0) → 타이머를 여기서부터 이어서 |
| tapCount | Integer | 지금까지 받은 쓰다듬기 횟수 (21 · 22 `tapCount` 중 가장 큰 값, 없으면 0) → 여기서부터 이어서 센다 (2026-12-01) |
| backgrounds · background | | '연결 시작'과 같음. `background`는 끊기기 전 마지막 배경, 그 배경이 그사이 지워졌거나 비활성이면 기본 배경 (2026-11-23 메이트 배경) |
| episode · outfit | | '연결 시작'과 같음. 이 연결을 시작할 때 정한 장면 · 의상 그대로 (2026-11-29). 16의 `intro`(도입 나레이션)는 없다: 이미 시작한 연결이라 (2026-12-03) |

> 2026-11-23 (12/1 베타 3단계): `sessionId` → `connectionId`, `targetMinutes` · `room` 삭제, `character` → `mate`

```json
{
  "connectionId": 512,
  "mate": { "id": 1, "name": "채린", "profileImageUrl": "https://cdn.../chaerin.png", "format": "CUBISM", "modelJsonUrl": "https://cdn.../chaerin/v3/chaerin.model3.json", "scale": 1.0, "offsetX": 0, "offsetY": 12 },
  "avatar": { "id": 1, "name": "기본 아바타", "profileImageUrl": "https://cdn.../avatar1.png", "format": "CUBISM", "modelJsonUrl": "https://cdn.../haru/v1/Haru.model3.json", "scale": 1.0, "offsetX": 0, "offsetY": 0 },
  "me": { "nickname": "승희", "profileImageUrl": "https://cdn.../avatar1.png" },
  "connectedSeconds": 1800, "presentSeconds": 1620, "cameraOnSeconds": 1700, "pipSeconds": 900,
  "minorRemainingSeconds": null,
  "serverTime": "2026-11-07T05:31:10Z"
}
```

> ✅ **200 OK**

> ❌ **404** CONNECTION_NOT_FOUND · **409** CONNECTION_ENDED (이미 자동 마감됨 → 연결 기록으로)

#### 서버가 하는 일

1. `last_heartbeat_at`을 지금으로 갱신 (자동 마감이 6시간 뒤로 밀림). 이벤트는 넣지 않음
2. 장면 · 의상은 시작(16) 때 이 연결에 고정한 것을 다시 읽는다 (`episode` · `outfit`). 첫마디는 응답에 없다. 이 연결의 첫마디 줄(16 `greeting`)이 대화에 이미 있으면 그대로 두고, 없으면(첫마디를 저장하기 전에 시작한 연결) 이때 한 줄 저장한다

> 2026-12-01: 2번을 적음 (옛: "`last_heartbeat_at`만 갱신". 코드는 장면을 다시 읽고 첫마디 줄이 없으면 저장하고 있었음)

#### 이 API 다음에 할 일

1. 메이트 Live2D를 다시 받아 연결 화면 그리기
2. 얼굴이 보이면 `PRESENT`, heartbeat 재시작

## 18. POST /api/connections/{connectionId}/events — 상태 기록
- 분류: 연결
- 설명: 카메라 상태(얼굴 보임 · 자리 비움 · 복귀)와 말 걸기 타이머를 1건씩 전송 → 저장 → eventId + 메이트 반응(표정)
- 와이어프레임: 연결 화면 카메라 인식 · 말 걸기 빈도

> 2026-11-23 (12/1 베타 4단계): **이벤트 4종으로 바꿈** `PRESENT` · `AWAY` · `RETURN` · `IDLE_TALK` (쉬는 시간 · 동작 이벤트 삭제). 응답은 `{eventId, reaction}`, 호감도는 이벤트로 바뀌지 않음(친밀도는 함께한 시간으로). 대사(`line`)는 아직 19번으로. 옛 이벤트 8종 내용은 2026-11-29에 지움 (규칙은 바로 아래 '베타 이벤트')

#### 베타 이벤트 (2026-11-23)

| type | 언제 | 반응 `reaction.trigger` |
| --- | --- | --- |
| `PRESENT` | 얼굴 감지 시작 (처음 · 카메라를 다시 켬) | 없음 (`reaction` null) |
| `AWAY` | 자리 비움 (10초 이상 안 보임, `occurredAt` = 안 보이기 시작한 시각) | `AWAY`, `intensity` = 이 연결에서 몇 번째 자리 비움인지 (1~3, 3 이상은 3) |
| `RETURN` | 자리 비움 뒤 다시 보임 | `RETURN` |
| `IDLE_TALK` | 말 걸기 빈도 타이머 (조용히면 안 보냄, 아래 '말 걸기') | `IDLE` |

- 요청 `{type, occurredAt}`. 모르는 type은 400 INVALID_EVENT. 같은 (`type`, `occurredAt`) 재전송은 200 + 기존 응답
- 응답 `eventId`(Long), `reaction`(Object, 없으면 null): `trigger` · `intensity` · `line`(지금은 null, 대사는 19) · `expression`(반응표의 표정 이름, 없으면 null) · `audio`(null)
- `occurredAt`이 연결 시작보다 이르면 시작 시각으로 맞춤
- 카메라 반응 범위(눈 맞춤 · 하품 등 동작 이벤트)는 확정 필요 (그때 type 추가)

#### 말 걸기 (2026-11-25, J-20)

메이트가 먼저 말을 거는 흐름. 타이머는 프론트, 대사는 서버(19)가 만든다.

1. 프론트 타이머: 설정(29 · 16 `settings`) `talkFrequency`가 `QUIET`면 안 함, `SOMETIMES`면 3분, `OFTEN`이면 1분 (2026-11-25 정함)
2. 마지막 대화(사용자가 보낸 말 · 받은 답장 · 반응 대사) 뒤로 그 시간 동안 대화가 없고 얼굴이 보이는 상태(`PRESENT` · `RETURN` 뒤)일 때 `IDLE_TALK`를 보낸다. 자리 비움 중에는 멈추고, 돌아오면 처음부터 센다. 보낸 뒤에도 처음부터 센다
3. 응답 `eventId`로 19를 불러 대사를 받아 말풍선으로 보여 준다 (`IDLE` 대사는 LLM이 최근 대화와 그 장면의 소재 하나를 보고 만든다. 7초 넘거나 실패하면 미리 쓴 대사)
- 간격은 정함(성욱 2026-11-25). 사용자가 설정 `talkFrequency`로 조절하는 지금 방식 그대로 (PM 2026-11-30, J-20)

```json
{ "eventId": 12344, "reaction": { "trigger": "AWAY", "intensity": 2, "line": null, "expression": "삐짐", "audio": null } }
```

#### 규칙

- 테이블: `connection_events`, `live2d_reaction_maps`(표정) · 인증: 필요
- `AWAY`의 `occurredAt`은 **안 보이기 시작한 시각** (10초 기다린 시각이 아님). 10초 안에 다시 보이면 아무것도 안 보냄 (고개 숙임 · 조명으로 잠깐 끊기는 것 무시)
- 카메라를 끄면 `AWAY`를 보내지 않음. 다시 켜서 얼굴이 보이면 `PRESENT`. 영상 · 얼굴 좌표는 보내지 않음
- 내 캠 타일의 아바타가 사용자 동작을 따라 하는 것은 프론트가 카메라 인식 결과로 매 프레임 직접 처리하고 서버를 부르지 않음
- 전송 실패 시 같은 내용으로 재시도 → 서버가 (`type`, `occurredAt`)으로 중복을 걸러 같은 응답을 돌려줌
- 이벤트로 친밀도 · 호감도는 바뀌지 않음 (친밀도는 22 정산)

> 2026-11-29: 옛 '공부 상태 기록'(이벤트 8종 `FOCUS` · `BREAK` · 동작 이벤트, `characters[]` · `affinity` 응답)을 지움. git 이력에 있음

> ✅ **201 Created** · 같은 (`type`, `occurredAt`)을 다시 보내면 **200 + 기존 응답**

> ❌ **400** INVALID_EVENT · **404** CONNECTION_NOT_FOUND · **409** CONNECTION_ENDED · **429** TOO_MANY_REQUESTS (한 사용자가 1분에 60번 넘게. 2026-12-02 보안 점검: 이벤트마다 이 연결의 이벤트를 다 다시 읽어서 끝없이 보내면 서버가 느려졌다. 평소 화면은 1분에 몇 번)

## 19. POST /api/connections/{connectionId}/events/{eventId}/reaction — 상태 반응 받기
- 분류: 대화
- 설명: eventId로 캐릭터 대사(LLM) + 감정 + 감정에 맞는 모션 · 표정 받기
- 와이어프레임: 연결 화면 말풍선 · 지문 · 표정
- 노션: https://app.notion.com/p/3d4b9a07e59282279b90814c77fa1129

#### 한 줄 요약

18번에서 받은 `eventId`로 그 상황(자리 비움 · 돌아옴 · 말 걸기)에 맞는 **메이트 대사 · 지문 · 표정**을 받습니다.

> 2026-11-04 (PM 결정 · 캐릭터 설정 DB): 대사는 캐릭터 설정(`character_lines`)에 **미리 쓴 대사를 상황마다 순서대로** 돌려 쓴다. AI 생성은 설정으로 꺼 둠(데모데이 이후). 그 캐릭터에 그 상황 대사가 없으면 서버 공통 고정 대사
> 2026-11-05 (승희, ADR 0022 결정 18): **상태 변화**(인사 · 자리 비움 · 돌아옴 · 쉬기 · 쉬기 끝)는 LLM이 대사와 감정(표정)을 같이 고른다. 미리 쓴 대사는 말투 예시 + 5초 대체 대사. **순간 동작**(졸음 · 하품 · 손 흔들기 · 고개 돌림)은 미리 쓴 대사 · 표정 그대로(매핑). 응답 모양은 그대로

#### 18 모션과 19 모션

| | 18 응답 | 19 응답 |
| --- | --- | --- |
| 역할 | 알아채는 즉시 동작 (사용자 쪽으로 돌아보기 등) | 말할 때 감정 동작 |
| 재생 | 받자마자 | 대사와 함께. null이면 18 동작 유지 |

#### 언제 부르나

> 2026-11-29: 베타 이벤트 기준으로 다시 씀 (옛 `FOCUS` · `BREAK` · 동작 이벤트 줄 삭제). 인사는 16 `greeting`이라 여기서 부르지 않음

| 상황 | 부르는 방법 |
| --- | --- |
| `AWAY` | `intensity: 1` → 1분 지나도 안 오면 같은 `eventId`로 `2` → 5분이면 `3` (이 강도는 프론트 타이머 기준. 18 `reaction.intensity`는 서버가 센 '이 연결에서 몇 번째 자리 비움'이라 다르다) |
| `RETURN` | `eventId`만 |
| `IDLE_TALK` (말 걸기) | `eventId`만 (18 '말 걸기') |
| `PRESENT` · 18에서 `eventId`가 null | 부르지 않음 |

#### 와이어프레임 대조

| 화면 요소 | 응답 필드 |
| --- | --- |
| 연결 화면 말풍선 | `characters[].content` |
| 말풍선 위 지문 | `characters[].narration` |
| 메이트 Live2D 표정 | `characters[].expression` (`motion`은 보통 null) |

- 테이블: `live2d_reaction_maps`(서버가 하나 고름), `llm_usages` · 인증: 필요

#### [POST] /api/connections/{connectionId}/events/{eventId}/reaction

#### 🛫 Request

> 2026-11-03: 요청 본문(requestId · intensity · tts) 추가, 대사 필드 이름은 `content`로 통일 (메시지 전송과 같음)

| 이름 | 타입 | 필수 | 설명 |
| --- | --- | --- | --- |
| requestId | String (UUID) | O | 프론트가 만든 요청 id. 응답에 그대로 돌아옴 (늦게 온 응답 걸러내기) |
| intensity | Integer | X | `AWAY`일 때만: 1 눈치 · 2 말 걸기(1분) · 3 서운함(5분). 없으면 1, 다른 이벤트는 무시. AWAY인데 1\~3 밖이면 400 INVALID_REQUEST |
| tts | Boolean | X | true면 대사 음성도 받음 (기본 false). 조건 · 크레딧은 아래 '음성' (2026-11-25) |

```json
{ "requestId": "5b1f...", "intensity": 1, "tts": false }
```

#### 🛬 Response

> 2026-11-04: 캐릭터별 배열 `characters`로 바꿈. `trigger`는 뺌, 호감도는 18번 응답으로 옮김, 캐릭터마다 `emotion` 추가

> 2026-11-04 (3차): 감정 · 동작 목록은 고정하지 않음. 디자이너가 만든 에셋에 따라 바뀌므로 데이터(`live2d_reaction_maps`)로 정함

> 2026-11-04 (2차): `characters`는 이번에 말하는 캐릭터만, 모션 · 표정은 감정 기준으로 고름 (18의 '알아채는' 동작과 역할이 다름)

| 이름 | 타입 | 설명 |
| --- | --- | --- |
| requestId | String | 요청의 `requestId` 그대로 |
| characters | Array | 이번에 말하는 캐릭터만 (1:1 룸이면 1개) |
| characters[].characterId | Long | 캐릭터 id |
| characters[].content | String | 말풍선 대사 (메신저처럼 짧게, 20 '규칙'. 2026-12-01: "한두 문장" 지시는 답 형식에서 빠짐) |
| characters[].narration | String | 말풍선 위 지문 (뜻은 20 `narration`과 같음, 2026-11-29). LLM 반응은 늘 지문을 쓴다(20처럼 턴을 고르지 않음, 2026-12-01). 미리 쓴 대사(`fallback` 포함)는 null |
| characters[].emotion | String | 대사의 표정 이름. **목록은 캐릭터 설정(`character_profiles.expressions`)이 정한다** (채린 · 서도현 모두 모델 표정 8개 `삐짐` · `행복` · `경멸` · `하품` · `화남` · `웃음` · `수줍음` · `집중`, 단계별 해금 없음. 모델 반응 표(`live2d_reaction_maps`)의 감정 이름과 같아서 그대로 표정 파일로 이어진다. 2026-11-29: 시트의 '해금 표정 4개'(채린 기본 · 웃음 · 짜증 · 부끄러움, 서도현 기본 · 옅은 미소 · 어이없음 · 멋쩍음)는 반응 표에 없는 이름이 많아 화면 표정이 안 바뀌어서 8개로 되돌림). 메이트(에피소드가 있는 캐릭터)는 답의 표정 칸이 고른다. 답 형식에는 표정 이름만 들어간다(2026-12-01 ADR 0053: 보기마다 언제 쓰는지 `character_profiles.expression_guide`는 답 형식에서 빠지고 실험실 메모로만 남음). **2026-11-30 (ADR 0050): 메이트 답은 구조화 출력이라 표정 칸은 목록 안의 값만 나온다(LLM이 목록 밖을 쓸 수 없음).** 그래도 목록 밖 · 빈 값이 오면 null(표정을 바꾸지 않음) — 19 반응과 20 답장이 같은 규칙. 답이 JSON이 아니면(구조화 출력을 못 하는 공급자 · 잘린 답) 표정을 고르지 않고 대체 대사로 간다(2026-12-01 ADR 0054: 옛 세 줄 글 읽기를 지움). 모션은 숨쉬기 같은 기본 동작뿐이라 `motion`은 보통 null. (2026-11-30: 에피소드 설정이 없는 캐릭터의 공통 감정 후보 `HAPPY` · `SHY` … 는 그 경로와 함께 지움, ADR 0051) ⚠️ 고정 대사(`fallback: true`)일 때 값은 확정 필요 (지금 구현은 null) |
| characters[].motion | Object | `group`, `file` — 감정에 맞는 모션 (없으면 null → 18 동작 유지) |
| characters[].expression | Object | `name`, `file` — 감정에 맞는 표정 (없으면 null) |
| characters[].fallback | Boolean | LLM 7초 초과로 고정 대사를 썼는지 |
| characters[].audioBase64 | String | 대사 음성 (mp3). 음성이 켜진 요청만(아래 '음성'), 아니면 null |
| charged | Integer | 이번에 깎인 크레딧 (음성 20, 아니면 0) (2026-11-25) |
| credits | Object | 차감 뒤 크레딧 (33의 `Credits`). `tts: true`로 보냈을 때만, 아니면 null (2026-11-25) |

> 2026-12-01: 파이프라인 v5 · 측정 정리(ADR 0053 · 0054)에 맞춤: `emotion`의 답 형식 설명(표정 이름만) · JSON이 아닌 답은 대체 대사, `narration`은 반응마다, 대사 길이 문구, 예시 지문을 지금 정의(속마음 · 처한 상황, 보이는 동작 없음)로

```json
{
  "requestId": "5b1f...",
  "characters": [
    {
      "characterId": 4,
      "content": "…어디 갔다 온 거야. 말도 없이.",
      "narration": "말도 없이 자리를 뜬 게 신경 쓰였다. 기다린 티는 내고 싶지 않다.",
      "emotion": "삐짐",
      "motion": null,
      "expression": { "name": "삐짐", "file": "…" },
      "fallback": false,
      "audioBase64": null
    }
  ],
  "charged": 0,
  "credits": null
}
```

> ✅ **200 OK**

> ❌ **400** INVALID_REQUEST (`requestId`가 없음, `AWAY`인데 `intensity`가 1~3 밖) · **404** CONNECTION_NOT_FOUND · EVENT_NOT_FOUND · **409** CONNECTION_ENDED (LLM을 기다리는 사이 연결이 끝난 때도, 줄을 남기지 않음) · **429** TOO_MANY_REQUESTS (한 사용자가 1분에 10번 넘게, 재전송은 세지 않음)

> 2026-12-02 (보안 점검): 429 추가. 반응은 매번 LLM이라 20의 횟수 제한 밖에서 비용이 끝없이 나갈 수 있었다. 평소 화면은 18 이벤트마다 한 번이라 1분에 몇 번

#### 서버가 하는 일

> 2026-11-30 (ADR 0051): 베타는 메이트(에피소드가 있는 캐릭터)만 쓴다. 에피소드가 없는 캐릭터의 옛 흐름(공통 프롬프트 `reaction.system` · 공통 감정 후보)은 지웠다. 그런 캐릭터는 LLM 없이 미리 쓴 대사(`character_lines` → 없으면 서버 공통 고정 대사, `fallback: false`)로 답한다

1. 이벤트 타입으로 trigger 결정 (응답에는 넣지 않음): `AWAY` · `RETURN` 그대로, 말 걸기 `IDLE_TALK` = `IDLE` (2026-11-25). AI 대사를 쓰는 trigger는 운영 설정 `reaction-llm-triggers`(`GREETING` · `AWAY` · `RETURN` · `IDLE`)
2. 메이트(에피소드가 있는 캐릭터, 2026-11-29): LLM 한 번이 답장(20)과 같은 고정 블록(`mate.system`, 2026-11-30 ADR 0047. 옛 `scene.reaction` 틀 · 말투 예시는 없앰)으로 답장과 같은 구조화 출력(표정 · 말투 · 소리 · 말 · 지문 칸, 2026-11-30 ADR 0050)을 쓴다. 넣는 것: 이번 연결 최근 대화 6줄(앞 반응 대사 · 16 첫마디 포함) + 상대 이름 · 지난 연결 흐름 · "방금 일어난 일" 한 줄. 장면 · 말투는 이 연결에 고정한 에피소드, 표정 칸이 비거나 목록 밖이면 null (2026-11-30, 20과 같은 규칙). 지문 칸은 반응마다 열린다(2026-12-01 ADR 0053, 20 `narration`의 지문 턴 규칙은 답장에만). 말 걸기(`IDLE`)는 그 장면의 소재 목록에서 하나를 랜덤으로 꺼낸다 (2026-11-30, 20 '서버가 하는 일'). 7초 넘거나 실패하면 미리 쓴 대사(`fallback: true`)
   - **반응 대사는 저장된다** (2026-11-30, ADR 0047): LLM이든 미리 쓴 대사든 `chat_messages`에 CHARACTER 줄로 남고(`reaction` = trigger 이름 `AWAY` · `AWAY_2` · `RETURN` · `IDLE`), 다음 답장(20) · 반응(19)의 이번 연결 대화와 22 흐름 카드에 들어간다. 그래서 말을 건 뒤 사용자가 "그게 뭔데?"라고 받으면 메이트가 자기가 꺼낸 얘기를 안다. 32 대화방 기록에 `trigger`와 함께 나온다(2026-12-01, 옛: 안 나옴). 같은 `requestId`로 다시 오면 처음 저장한 줄을 둔다
   - **재전송** (2026-12-02): 같은 `requestId`로 다시 오면 처음 저장한 줄을 그대로 돌려준다. LLM · 음성을 다시 만들지 않는다(20 재전송과 같음): `content` · `narration`만, `emotion` · `motion` · `expression` · `audioBase64`는 null, `fallback` false, `charged`는 처음 깎은 값, `credits`는 처음처럼 `tts: true`로 보냈을 때만. 같은 `requestId`가 동시에 와도 음성은 한 번만 만든다(늦은 쪽은 재전송 응답). 전에는 매번 LLM · 음성을 다시 만들어, 같은 `requestId`로 돌리면 크레딧 한 번으로 음성을 계속 받을 수 있었다
3. 감정에 맞는 모션 · 표정을 `live2d_reaction_maps`에서 하나 고름 (같은 감정의 행이 여러 개면 같은 확률)
4. `tts: true`면 음성 생성 (아래 '음성')
- 친밀도 · 호감도는 바꾸지 않음. 같은 `eventId`로 intensity를 올려 다시 불러도 마찬가지
- ⚠️ 확정 필요 (J-04): 위 3번처럼 모션 · 표정을 감정으로 고르면 `intensity` 2 · 3은 대사(와 감정)에만 쓰인다. 그러면 `live2d_reaction_maps`의 `AWAY` 강도 2 · 3 행을 고르는 곳이 없다 (18은 강도 1). 강도별 동작을 어디에 쓸지 정하기

#### 음성 (2026-11-25, 말 걸기 목소리)

- 켜지는 조건: 28 '음성'과 같음. 요청 `tts: true` + 설정 `voiceEnabled`(29) true + 크레딧 20 이상. 하나라도 아니면 글만 (에러 아님)
- 대사 전체를 mp3 하나로 만들어 `audioBase64`에 담는다 (한두 문장이라 스트리밍하지 않음). 목소리 · 말 빠르기는 28과 같음 (메이트 목소리, ADR 0036). 읽기용 정리(지문 · 이모지 빼기)도 28과 같음
- 크레딧: 음성을 만들었을 때만 20 (`charged`), 내역 문구 `보이스 대화 · 채린`. 같은 `requestId`는 한 번만. 음성을 만든 사이 잔액이 모자라지면 깎지 않고 음성도 주지 않음
- 음성을 만들지 못하면(공급자 오류 · 읽을 게 없음) `audioBase64` null, 깎지 않음
- 기본 음성 공급자는 가짜(무음 mp3)라 비용이 들지 않음 (28과 같음)

> 2026-11-06 (승희): LLM 마감 5초 → 7초 (19 · 20 · 22 · 28 같은 시간. 3~6문장 답이 5초면 22턴 중 4번 대체 대사). 상태 반응에 넣는 것을 줄임: 답장용 말투 샘플 대신 이 상황 · 단계의 미리 쓴 대사 두 줄 + 관계 설명 한 줄. 대사 길이 "말풍선 2줄 이내" → "한두 문장"

#### 프론트 참고

- 응답의 `requestId`가 마지막으로 보낸 것이 아니면 버림 (복귀했는데 늦게 도착한 '자리 비웠어?' 방지)
- `motion` 재생 → `expression` 적용 → `content`를 말풍선 · 채팅 로그에 표시 → 입 모션
- `emotion`은 표시 · 기록용 문자열이다. 목록이 디자이너 에셋에 따라 바뀌므로 고정 enum으로 분기하지 말고, 화면은 서버가 준 `motion` · `expression` 파일로 그린다 (null이면 재생하지 않음)

## 20. POST /api/connections/{connectionId}/messages — 메시지 전송
- 분류: 대화
- 설명: 메시지 → 메이트 답장(대사 · 말풍선 위 지문 · 표정) + 표정 · 모션 (음성 선택). 옛 호감도 변화도 오지만 화면에는 쓰지 않는다
- 와이어프레임: SCR-17 채팅 패널
- 노션: https://app.notion.com/p/62bb9a07e592830dba5701795f33ec24

#### 한 줄 요약

캐릭터 1명을 골라 대화합니다. **답장 · 감정 모션 · 호감도 변화**를 한 번에 받습니다. 응답은 그 캐릭터 1명의 답장이고(필드는 19번 `characters[]` 한 칸과 같음), 채팅으로 바뀐 호감도(`affinity`)가 추가됩니다. `eventId`는 없습니다 (채팅은 `connection_events`에 저장되지 않음). 크레딧이 빠져서 횟수 제한은 없고, 남용 방지용 속도 제한만 있습니다.

#### 와이어프레임 대조

| 화면 요소 | 이 API가 하는 일 |
| --- | --- |
| SCR-17 채팅 패널 '메시지 입력' | `content`, `inputType = TEXT` (누르고 말하기는 `VOICE`) |
| SCR-17 빠른 답장 | `inputType = QUICK` |
| SCR-17 메이트 말풍선 · '입력 중…' | `content` (기다리는 동안 입력 중 표시), 말풍선 위 지문 `narration` |
| 메이트 Live2D 표정 | `expression` (`motion`은 보통 null) |
| 채팅 상대 | 요청 `characterId` = 이 연결의 메이트 |
| 대화 모드 기본 · 고급 | 요청 `mode` |

- 테이블: `conversations`, `chat_messages`, `relation_logs`(CHAT), `llm_usages` · 인증: 필요

#### [POST] /api/connections/{connectionId}/messages

#### 🛫 Request

> 2026-11-04: 대화할 캐릭터 `characterId` 추가

| 이름 | 타입 | 필수 | 설명 |
| --- | --- | --- | --- |
| requestId | String (UUID) | O | 재전송돼도 한 번만 처리 |
| characterId | Long | O | 대화할 메이트 (이 연결의 메이트만 가능) |
| content | String | O | 1~300자 |
| inputType | String | O | `TEXT` 직접 입력 / `QUICK` 빠른 답장 / `VOICE` 누르고 말하기(STT 글자) |
| mode | String | X | 대화 모드 `BASIC`(기본, 크레딧 없음) · `ADVANCED`(고급, 1턴 30). 없으면 `BASIC` |
| tts | Boolean | X | true면 답장 음성도 받음 (기본 false). **28 스트리밍에서만** 음성을 흘려 보냄 (28 '음성'). 20은 무시하고 `audioBase64`는 늘 null (2026-11-24) |

> 2026-11-23 (12/1 베타): `inputType`에 `VOICE`, `mode` 추가. 고급 모드에 쓸 AI 모델은 운영 설정(`capsule.llm.advanced-model`)이고 정해지기 전까지는 기본 모드와 같은 모델 (확정 필요)

```json
{ "requestId": "9c3a...", "characterId": 1, "content": "이거 너무 어려워", "inputType": "QUICK", "mode": "ADVANCED", "tts": false }
```

#### 🛬 Response

> 2026-11-03: 응답을 '상태 반응 받기'와 같은 모양으로 맞춤 (모션 · 표정 · 호감도 · fallback · 음성). `eventId`는 뺌 (채팅은 상태 이벤트가 아니라 DB `connection_events`에 없음)

> 2026-11-04: 19번과 같은 캐릭터별 배열 `characters[]`로 바꿈. 캐릭터마다 `emotion` 추가, `affinity`는 캐릭터 안으로

> 2026-11-04 (2차): 요청에서 캐릭터 1명을 고르므로 `characters[]` 배열을 없애고 그 캐릭터의 필드를 맨 위로 올림 (`characterId` 포함)

| 이름 | 타입 | 설명 |
| --- | --- | --- |
| requestId | String | 요청 id 그대로 (늦게 온 답 걸러내기) |
| characterId | Long | 요청의 `characterId` 그대로 |
| userMessageId · replyMessageId | Long | 이번 사용자 말 · 메이트 답장의 `messageId` (32와 같은 값, 55 메시지 지우기에 씀). 재전송이어도 같은 값. 대체 대사 · 안전 경고 답장도 저장되므로 값이 있다 (2026-12-01 프론트 요청: 통화 중 방금 주고받은 말을 32를 다시 부르지 않고 지울 수 있게). 28은 `done`에 들어감 |
| content · emotion · motion · expression · fallback · audioBase64 | | 19번 `characters[]` 한 칸과 같음. `emotion` · `expression`은 첫 문장의 표정 |
| lines | Array | 문장마다의 표정 (2026-12-01). `content`(그 문장) · `emotion`(표정 이름, 없으면 null) · `expression`(`name` · `file`, 없으면 null) 순서대로. 이어 붙이면(공백 하나) 위 `content`와 같다. 프론트는 그 문장을 보여 주거나 읽는 동안 그 표정을 켠다(null이면 앞 표정 그대로). 음성이 켜진 턴은 28 `audio` 조각에도 그 조각 문장의 표정이 붙는다. 대체 대사 · 안전 경고 · 재전송은 `content` 전체 한 줄에 표정 null |
| narration | String | 말풍선 **위에** 보여 줄 지문 (제타처럼 짧은 서술). **이 연결에 고정한 에피소드(장면) 안에서 이 말을 하는 지금 메이트의 속마음과 처한 상황**이다. 근거는 지금 장면과 이 대화에 나온 것뿐. 눈에 보이는 것(손 · 시선 같은 동작, 표정, 옷, 배경)은 화면이 보여 주므로 쓰지 않는다. 길이 제한 없음. 음성으로 읽지 않는다. **지문은 코드가 정한 턴에만 있다** (2026-12-01, ADR 0053): 이번 연결에서 메이트가 아직 말하지 않았거나(첫 답), 메이트의 최근 말 두 개(16 첫마디 · 19 반응 포함)에 지문이 없을 때만. 그래서 많아야 세 답에 하나다. 다른 턴 · 대체 대사 · 안전 경고는 null (2026-11-29) |
| affinity | Object | 호감도 (화면에서는 아직 쓰지 않음): `delta`, `points`, `stage` · `stageName`, `level`, `levelUp`. `delta`는 이번 말의 태도로 바뀐 점수 (2026-12-02 되살림, ADR 0058): 답장 앞 정책 읽기(결정 모델 객관식, ADR 0057)가 상대 태도를 고르고 점수표로 넣는다 — 애정 +3 · 고민 털어놓음 +3(연결당 1회) · 칭찬 +2 · 고마움 +2 · 근황 +1 · 궁금 +1 · 단답 0(되풀이 −1) · 불평 −1 · 놀림 −2 · 무례 −4(되풀이 −6) · 혐오/성적 −10 & 지금 값의 −30%(그날은 더 오르지 않음) · 평범 0 (2026-12-02: 11-07 승희 표로, 11/29까지 운영에서 돌던 값. 옛: 11-04 PM 표(칭찬 +1 · 고마움 +1 · 고민 +2 · 무례 −2 · 혐오 −5)라 평범한 대화가 거의 반영되지 않았다. 확정 필요: 베타 데이터로 조정). 같은 종류가 최근 10번의 판정에 2번 넘으면 0, 하루 오름 상한은 relation 설정 `chat-daily-gain-cap`(지금 25), 확신 0.6 미만은 0 · 무례 · 혐오는 0.8 미만이면 무례. 결정 모델 실패 · 대체 대사 턴은 0 |
| mode | String | 이 답장에 쓴 대화 모드 (`BASIC` · `ADVANCED`) |
| charged | Integer | 이번에 깎인 크레딧 (기본 0 · 고급 30). `fallback`이면 0 |
| credits | Object | 차감 뒤 크레딧 (33의 `Credits`). 상단 바 갱신용 |
| safety | String | 안전 경고를 받은 턴이면 `WARNING`, 아니면 null. 이때 `content`는 정해진 거절 대사 |
| background | Object | 늘 null (2026-11-30): 배경은 연결 시작(16)에서 정한 에피소드 배경으로 고정하고 답장마다 바꾸지 않는다 (아래 '배경'). 프론트 계약이라 칸은 둔다 |
| voice | Boolean | 이번 턴에 음성을 보냈는지 (28 '음성'). 20 · 재전송은 늘 false (2026-11-24) |

> 2026-12-01: `narration` 정의를 답 형식 문구에 맞춤("왜 이렇게 말하는지"를 뺌: 방금 한 말을 설명하는 지문이 나왔다) · 지문 턴 규칙 추가 · 예시 지문을 지금 정의로 (ADR 0053)

> 2026-11-23 (12/1 베타): `mode` · `charged` · `credits` · `safety` 추가

> 2026-11-23 (메이트 배경, ADR 0032): `background` 추가

> 2026-11-30 (ADR 0051): 옛 호감도의 말의 종류 12개 · 점수표 · 결정 모델 판정(2026-11-04 · 11-07 메모와 표)은 지웠다. 메이트는 점수를 매기지 않고 `affinity.delta`는 늘 0. 점수표는 git 내력(`docs/decisions/0022`)에만 남는다

> 2026-12-02 (ADR 0058): 호감도 되살림. 따로 판정 호출을 두지 않고 v10 정책 읽기(ADR 0057)의 객관식에 '상대 태도' 문항 하나를 더한다(비용 · 지연 추가 없음). 점수표 · 상한은 위 `affinity` 행. 호감도는 22 친밀도 인정에 보너스로 들어간다('친밀도 규칙')

```json
{
  "requestId": "9c3a...",
  "characterId": 4,
  "userMessageId": 1042,
  "replyMessageId": 1043,
  "content": "갑자기 그런 말 하지 마. …이상하잖아.",
  "narration": "칭찬 같은 말은 아직 어색하다. 창문 단속이나 마저 하고 싶다.",
  "emotion": "수줍음",
  "motion": null,
  "expression": { "name": "수줍음", "file": "…" },
  "lines": [
    { "content": "갑자기 그런 말 하지 마.", "emotion": "수줍음", "expression": { "name": "수줍음", "file": "…" } },
    { "content": "…이상하잖아.", "emotion": "삐짐", "expression": { "name": "삐짐", "file": "…" } }
  ],
  "affinity": { "delta": 0, "points": 50, "stage": 1, "stageName": "처음 만남", "level": 1, "levelUp": false },
  "fallback": false,
  "audioBase64": null,
  "mode": "BASIC", "charged": 0, "credits": { "…": "33의 Credits" },
  "safety": null, "background": null, "voice": false
}
```

> ✅ **200 OK**

> ❌ **400** EMPTY_MESSAGE · INVALID_REQUEST (300자 초과 · 없는 `inputType` · `mode`) · CHARACTER_NOT_IN_SESSION · **403** CHAT_SUSPENDED (안전 위반 반복, `detail.until` = 풀리는 시각) · **404** CONNECTION_NOT_FOUND · **409** CONNECTION_ENDED · CREDIT_INSUFFICIENT (고급 모드인데 크레딧이 30보다 적음, `detail.credits`) · **429** TOO_MANY_REQUESTS (1분에 30번) · DAILY_CHAT_LIMIT (기본 모드 공정 사용 상한, 아래 '하루 상한')

#### 하루 상한 (2026-12-01, ADR 0056)

- 기본 모드(크레딧 0) 답장은 사용자마다 하루(0시 KST) **300번**까지. 넘으면 **429 DAILY_CHAT_LIMIT**, `detail.resetAt` = 풀리는 시각(다음 0시, ISO). 고급 모드(크레딧을 씀)는 세지 않는다. 같은 `requestId` 재전송은 세지 않는다
- 남용(자동 입력 등)으로 비용이 끝없이 나가는 것을 막는 선이다. 평소 사용(하루 20번 안팎)은 닿지 않는다. 값은 운영 설정 `capsule.dialogue.basic-daily-limit` (0이면 끔)

#### 대화 모드 · 크레딧 (2026-11-23, 33 '크레딧 규칙')

- 고급 모드는 LLM을 부르기 전에 잔액을 보고, 30보다 적으면 409 CREDIT_INSUFFICIENT (아무것도 저장하지 않음, SCR-34). 프론트는 기본 모드로 바꿔 다시 보냄
- 답장이 성공한 뒤에 30을 깎는다 (`requestId`로 한 번만). 대체 대사(`fallback`) · 안전 경고 턴은 깎지 않음
- 기본 모드는 크레딧을 보지도 깎지도 않음 (크레딧이 0이어도 기본 채팅은 계속)

#### 안전 (2026-11-23, PRD 11.1 · 피그마 SCR-36)

- 사용자 말을 LLM에 넘기기 전에 검사한다. 위반이면 LLM을 부르지 않고 정해진 거절 대사로 답하고 `safety: "WARNING"`, `safety_strikes`에 기록
- 24시간 안에 위반이 3번이면 그때부터 24시간 대화 정지 → 그동안 20 · 28은 403 CHAT_SUSPENDED (확정 필요: 횟수 · 기간, 반복 시 늘릴지)
- 무엇을 위반으로 볼지(탐지 기준)는 확정 필요: 지금은 판정 자리만 있고 아무것도 잡지 않음 (TODO judgment). 답변 쪽 검사도 기준이 정해지면

#### 배경 (2026-11-23, ADR 0032 → 2026-11-30 ADR 0051)

- 배경은 메이트마다 여러 장(`character_backgrounds`)이고, 연결 시작(16)에서 정한 에피소드의 배경으로 시작한다 (16 `backgrounds` · `background`, ADR 0041)
- **에피소드 배경으로 고정, 답장마다 바꾸지 않음** (2026-11-30): 응답 `background`는 늘 null이고 `connections.background_code`는 16 · 17이 쓴다. 답장 뒤 결정 모델이 배경을 고르던 옛 규칙(ADR 0032, 에피소드 배경이 없는 메이트용)은 지웠다

#### 서버가 하는 일

> 2026-11-29 메이트(채린 · 서도현, 에피소드가 있는 캐릭터)는: 답장 전 결정 모델 없이 코드가 기억 · 로어북 카드를 키워드로 고르고, LLM 한 번이 `표정 / 지문 / 말` 세 줄로 답한다(표정 = `emotion`, 지문 = `narration`, 말 = `content`). 2026-11-30 (ADR 0050): 세 줄 글 대신 구조화 출력(칸이 정해진 JSON: 표정 · 말투 · 소리 · 말 · 지문 순서)으로 받는다. 표정 · 말투 · 소리 칸은 그 메이트의 목록 안에서만 고를 수 있다(공급자가 막음). 말 칸이 지문보다 앞이라 첫 대사가 빨리 나온다. 장면 · 말투는 이 연결에 고정한 에피소드(51), 이번 연결 대화는 최근 30개(2026-11-30부터 19 반응 대사 포함, ADR 0047). 옛 호감도 점수는 매기지 않는다.

> 2026-11-30 (ADR 0051): 베타는 메이트(채린 · 서도현, 에피소드가 있는 캐릭터)만 쓴다. 에피소드가 없는 캐릭터의 옛 흐름(결정 모델이 아는 사실 하나 고르기 · 공통 프롬프트 `chat.system` · `chat.context` · 공통 감정 후보 · 말의 종류 → 점수)은 지웠다. 그런 캐릭터는 LLM 없이 대체 대사(`REPLY_FALLBACK` 미리 쓴 대사 → 없으면 공통 대체 대사, `fallback: true`)로 답한다

> 2026-11-30 (ADR 0047): 그 상황에서 하는 식(AI 질문 · 만남 · 연락처 · 고백 · 알려 달라는 말)은 로어북 키워드 카드가 아니라 늘 들어가는 규칙이다(키워드로는 "너 혹시 AI 아니야?"를 놓쳤다). 로어북은 설정 카드만, 한 글자 키는 낱말로 홀로 있거나 조사가 붙었을 때만 걸린다. 기억(5): 고치기 · 지우기는 확신도 0.6 이상일 때만, 20개를 넘어 못 고르면 늘 알아야 하는 것(PROFILE)을 뺀 나머지 중 덜 중요한 것을 버린다, 날짜가 있는 기억은 오늘과의 거리를 붙여 넣는다("11/30(오늘) 면접")

> 2026-11-30 (PM 결정, ADR 0042): 메이트 답장은 **사용자가 꺼낸 얘기를 이어 간다**. 말투 예시 · 대화 예시(few-shot)는 넣지 않는다(예시 문장 · 소품을 되풀이했다). 메이트가 먼저 꺼내는 얘기(장면의 소재 목록에서 하나)는 **할 말이 없을 때만**: 말 걸기(19 `IDLE`)와, 사용자가 심심하다 · 아무 얘기나 해 달라고 하거나 "ㅇㅇ" · "ㅋㅋ"처럼 자음만 보낼 때. 정해진 턴마다 꺼내던 것 · 연결을 넘어 이어지는 이야기 · 메이트 오늘 근황(`character_lines` TODAY)은 없앴다(근황은 물어보면 LLM이 장면 안에서 답한다). 지문의 동작 · 소품은 허용하되, 메이트와 사용자는 각자 자기 자리에서 영상통화로 이어져 있다

1. 사용자 메시지 저장 (`chat_messages`)
2. 답장 전 결정 모델 없이 코드가 기억 · 로어북 카드를 키워드로 고른다 (2026-11-29, ADR 0037)
3. LLM 한 번: 고정 블록(`mate.system`: 정체성 · 이 연결에 고정한 에피소드(51)의 장면 · 말투 · 규칙 · 답 형식) + 이번 연결 대화 최근 30개(19 반응 대사 · 16 첫마디 포함, ADR 0047 · 0053) + 이번 말 앞의 상황 카드(상대 이름 · 기억 · 로어북 · 지난 연결 흐름 최근 2장) → 구조화 출력 JSON `{voice, sound, lines: [{expression, line}], narration}` (문장마다 표정 · 말 = `lines`, 이어 붙인 말 = `content`, 첫 문장 표정 = `emotion`, 지문 = `narration`, 말투 · 소리는 음성 태그로만 28 '음성'). 답이 JSON이 아니거나 말이 비면 대체 대사 (2026-12-01: 표정 한 칸 + 말 한 칸이던 것을 문장마다로. 한 표정이 답 전체를 덮어 마지막 문장에서 어색했다)
   - 코드가 세서 그 턴에만 넣는 것 (2026-12-01, ADR 0053): 지문 칸은 지문 턴에만 열린다(위 `narration`, 다른 턴은 빈 값만 허용). 최근 메이트 답 5개 중 질문으로 끝난 게 2개 이상이면 카드 끝에 "이번 답: 묻지 않고 받는다", 같은 말끝이 3개 이상이면 "이번 답: 말끝을 바꾼다". 장면 소재는 할 말이 없을 때만: 심심하다 · 아무 얘기나 해 달라는 말, 또는 자음 · 말줄임("ㅇㅇ" · "ㅋㅋ")만 두 번 연속이고 그 사이 메이트 말이 질문이 아닐 때 (한 번에 꺼내면 하던 얘기가 끊겼다)
4. 감정에 맞는 모션 · 표정을 `live2d_reaction_maps`에서 고름 (표정 칸이 비거나 목록 밖이면 null)
5. 7초 넘으면 대체 대사 + `fallback: true` (2026-11-06: 5초 → 7초). 호감도는 어느 턴이든 바뀌지 않는다 (0점으로 그날 대화 턴만 센다)
6. 답장을 보낸 뒤 따로: 이번 말에서 기억할 것을 결정 모델이 고름 (무시 · 추가 · 고치기 · 지우기) → `character_memories`. 20개를 넘으면 가장 덜 중요한 하나를 버림. 전화번호 같은 긴 숫자는 저장하지 않음

#### 규칙

- 답 길이: 답 형식의 '말' 칸 설명이 "메신저처럼 짧게(따옴표 없이)"다. 문장 수는 정하지 않는다 (2026-12-01 ADR 0053: "한두 문장, 길어도 세 문장"을 뺌. 2026-11-30: 길이를 보여 주던 대화 예시를 뺌. 에피소드 없는 캐릭터용 운영 설정 `reply-min-sentences` · `reply-max-sentences`는 지움, ADR 0051)
- 같은 `requestId`를 다시 보내면 저장된 답장을 그대로 돌려줌. 속도 제한(1분에 30번) 횟수에 세지 않음. 이때 `affinity.delta`는 0, `emotion` · `motion` · `expression`은 null (처음 응답의 값은 다시 주지 않음). 첫 요청이 아직 처리 중일 때 온 재전송은 첫 요청이 끝날 때까지 기다렸다가 같은 답장을 받음

> 2026-11-29: 쉬는 시간 · 공부 중 수다 규칙(J-14) · 일시정지 줄을 지움 (베타에 쉬는 시간 · 일시정지가 없음)

> 2026-11-05: 속도 제한 1분에 10번 → 30번 (승희 요청)

> 2026-11-06: 답 길이 공부 중 1\~2문장 · 쉬는 시간 2\~4문장 → 둘 다 3\~6문장 안팎 (승희 결정. 1\~2문장은 대화가 끊기고 캐릭터가 밋밋했음. 바꾸기 전 값은 PM 확정이었음 → PM 공유 필요)

> 2026-11-06 (2차): 답 길이 문장 수를 캐릭터 문구에서 운영 설정으로 뺌 (`reply-min-sentences` · `reply-max-sentences`, 기본 3 · 6, 승희 요청). 숫자를 바꿔 보며 정할 수 있게 → 2026-11-30 지움 (메이트는 답 형식 문구가 정함)

## 21. POST /api/connections/{connectionId}/heartbeat — heartbeat
- 분류: 연결
- 설명: 1분마다 생존 신호. 비정상 종료 판단 기준
- 와이어프레임: 연결 화면이 열려 있는 동안
- 노션: https://app.notion.com/p/e6db9a07e59283b48e8681b64ccebdfb

#### 설명

탭이 열려 있다는 신호입니다. **1분마다** 보냅니다(PIP · 카메라를 끈 동안에도). 비정상 종료를 알아채는 기준이자, 이어하기에서 '언제부터 끊겼는지'의 기준입니다.

#### 와이어프레임 대조

화면 요소 없음. 연결 화면이 떠 있는 동안 계속.

- 테이블: `connections.last_heartbeat_at` · `heartbeat_connected_seconds` · `heartbeat_present_seconds` · 인증: 필요

#### [POST] /api/connections/{connectionId}/heartbeat

#### 🛫 Request

> 2026-11-23 (12/1 베타 4단계): 요청을 연결 기준 누적값 4개로, 응답 204 → 200 `{minorRemainingSeconds, serverTime}`. 에러 INVALID_STUDY_TIME → INVALID_CONNECTION_TIME

모두 연결 시작부터 누적(초).

| 이름 | 타입 | 필수 | 설명 |
| --- | --- | --- | --- |
| connectedSeconds | Integer | O | 연결 시간 (통화 시간) |
| presentSeconds | Integer | O | 함께한 시간 = 카메라가 켜져 있고 얼굴이 보인 시간 |
| cameraOnSeconds | Integer | O | 카메라를 켠 시간 |
| pipSeconds | Integer | O | PIP로 띄운 시간 |
| tapCount | Integer | X | 이번 연결에서 메이트를 쓰다듬은 횟수 (연결 시작부터 누적, 2026-12-01). 없으면 지난 값 그대로 |

```json
{ "connectedSeconds": 1800, "presentSeconds": 1620, "cameraOnSeconds": 1700, "pipSeconds": 900, "tapCount": 12 }
```

검사: 0 ≤ `presentSeconds` ≤ `cameraOnSeconds` ≤ `connectedSeconds` ≤ 시작부터 지난 시간, 0 ≤ `pipSeconds` ≤ `connectedSeconds`, 0 ≤ `tapCount` ≤ 100,000

- `tapCount`는 누적값이라 서버는 지금까지 받은 값보다 큰 값만 저장한다(줄어든 값 · 늦게 온 heartbeat는 무시). 자동 마감(6시간)되면 마지막으로 받은 값이 연결 기록에 남는다

> 2026-12-01: `tapCount` 추가 (프론트 요청: 연결 기록의 「이번 통화에서 쓰다듬은 횟수」를 다른 기기 · 탭에서도 보이게)

#### 🛬 Response

| 이름 | 타입 | 설명 |
| --- | --- | --- |
| minorRemainingSeconds | Integer | 만 19세 미만이면 오늘 남은 연결 시간(초), 아니면 null. 0이면 22를 `endType: MINOR_LIMIT`로 부름 |
| serverTime | String | 서버 시각 |
| stageUp | Object | 이번 heartbeat로 친밀도 단계가 오를 만큼 함께했으면 `{ stage, stageName, unlocked[] }`, 아니면 null. 연결 중 '새 표정이 열렸어요' 알림 (SCR-56). 연결마다 단계당 한 번만 (2026-11-24 (화면 대조)) |

> 2026-11-24 (화면 대조): `stageUp` 추가. 미리보기: 이번 연결의 `connectedSeconds`(2026-12-01, 옛 `presentSeconds`)를 22와 같은 규칙(하루 2시간 · 대화 없으면 절반 · 그날 호감도 오름에 따라 최대 1.5배)으로 인정했을 때의 단계. 실제 정산 · 해금 기록은 22에서 (그래서 연결 중 알림을 본 표정도 22 `unlocked`에 다시 나옴). 알려진 한계: 미리보기는 heartbeat 시각, 22는 끝난 시각으로 "그날"(오전 5시 기준)을 정해서, 연결이 오전 5시를 넘기면 22 정산이 알림보다 낮을 수 있음(다음 날 대화가 없으면 절반) — 확정 필요

> ✅ **200 OK**

> ❌ **400** INVALID_CONNECTION_TIME (본문이 없거나 위 검사에 걸림) · **404** CONNECTION_NOT_FOUND · **409** CONNECTION_ENDED → 이미 끝난 연결. 연결 기록으로

- 400이어도 **생존 신호(`last_heartbeat_at`)는 갱신**하고, 값만 저장하지 않음 (시계 차이로 1초 넘쳐도 끊긴 연결이 되지 않게)

#### 비정상 종료 정책

| 상황 | 서버 처리 |
| --- | --- |
| heartbeat가 2분 넘게 없음 | '끊긴 상태'로 보고 기다림 (연결은 진행 중 유지) |
| 다시 로그인 · 새로고침 | 내 정보 · 홈 조회에 `activeConnection` → 이어하기 팝업 → 연결 이어하기 |
| 6시간 동안 이어하지 않음 | 배치가 자동 마감: `ended_at = last_heartbeat_at`, `end_type = AUTO_CLOSED`, 정산 · 관계 갱신까지. 시간 칸은 마지막 heartbeat 값으로 저장 (받은 값이 없으면 0) |
| 자리 비움 10분 (카메라 끔이면 입력 없음 10분) | 프론트가 메이트 인사 뒤 22를 `endType: AUTO_AWAY`로 부름 |
| 만 19세 미만 오늘 3시간 | 프론트가 22를 `endType: MINOR_LIMIT`로 부름 |

## 22. POST /api/connections/{connectionId}/end — 연결 끊기
- 분류: 연결 기록
- 설명: 연결 끊기 + 정산 → 연결 시간 · 함께한 시간 · 자리 비움 · 친밀도 변화 · 완료 대사
- 와이어프레임: 연결 끊기 → 연결 끝 화면
- 노션: https://app.notion.com/p/b8db9a07e59282549ca381dbe650bd11

##### 한 줄 요약

연결을 끊고 결과를 확정합니다. **연결 시간 · 함께한 시간 등은 프론트가 계산해서 보내고**, 서버는 그 값을 저장해(주간 · 월간 기록용) 친밀도 정산과 마무리 한마디를 돌려줍니다. 이미 끝난 연결이면 같은 결과를 다시 줍니다 (연타 · 자동 마감과 겹쳐도 안전).

> 📏 측정은 **자리에 있다 / 없다**뿐이라 '집중'이 아니라 **'함께한 시간'(자리 지킴)**으로 표현합니다.

##### 와이어프레임 대조

| 화면 요소 | 값의 출처 |
| --- | --- |
| 연결 화면 '연결 끊기' | 이 API 호출 |
| 연결 끝 화면 시각 | 응답 `startedAt` · `endedAt` |
| 연결 시간 · 함께한 시간 · 자리 비움 | **프론트 계산값** (요청으로 보낸 값을 그대로 돌려줌) |
| 돌아온 횟수 · 나눈 말 수 | 응답 `returnCount` · `messageCount` |
| 친밀도 막대 · 단계 상승 · 열린 것 | 응답 `relation` (아래 '친밀도 규칙') |
| 마무리 한마디 | 응답 `closingLine` |
| 베타 평가 카드 (SCR-55) | 응답 `betaFeedbackAvailable` |

- 테이블: `connections`, `user_character_relations`, `relation_daily`, `relation_settlements`, `conversation_recaps`, `llm_usages` · 인증: 필요

> 2026-11-29: 옛 공부 종료 화면(H09 · H10 목표 · 레벨 · 캡슐 카드) 대조를 연결 끝 화면 기준으로 다시 씀

##### [POST] /api/connections/{connectionId}/end

> 2026-11-23 (12/1 베타 4단계): 요청을 heartbeat와 같은 누적값 4개 + `endType`으로. 응답 시간 칸 `connectedSeconds` · `presentSeconds` · `awaySeconds`, `messageCount`, `mate`에 `illustrationUrl` · `myRole`. 친밀도(`relation`)는 다음 단계에서 바꿈

##### 🛫 Request

| 이름 | 타입 | 필수 | 설명 |
| --- | --- | --- | --- |
| connectedSeconds · presentSeconds · cameraOnSeconds · pipSeconds | Integer | O | 21 heartbeat와 같음 (검사도 같음) |
| tapCount | Integer | X | 쓰다듬은 횟수 누적 (21과 같음, 2026-12-01). 없으면 마지막 heartbeat 값 |
| endType | String | X | `NORMAL`(직접 끊기, 기본) · `AUTO_AWAY`(자리 비움 · 입력 없음 10분) · `MINOR_LIMIT`(청소년 3시간) · `CANCELLED`(전화 받기 연출 중 취소, 통화 화면을 열기 전, 2026-11-28 아래 '취소') |

```json
{ "connectedSeconds": 1920, "presentSeconds": 1500, "cameraOnSeconds": 1800, "pipSeconds": 900, "endType": "NORMAL" }
```

- 자리 비움(`away_seconds`)은 서버가 이벤트(`AWAY` → 다음 `PRESENT` · `RETURN` · 끝)로 계산해 저장 (`cameraOnSeconds − presentSeconds`를 넘지 않게)
- 기간별 통계는 `connections`의 이 값들을 더해서 계산

##### 🛬 Response

| 이름 | 타입 | 설명 |
| --- | --- | --- |
| connectionId | Long | 연결 id |
| startedAt · endedAt · endType |  | `NORMAL` / `AUTO_CLOSED` / `AUTO_AWAY` / `MINOR_LIMIT` / `CANCELLED` |
| connectedSeconds | Integer | 연결 시간 |
| presentSeconds | Integer | 함께한 시간 |
| awaySeconds | Integer | 자리 비움 |
| cameraOnSeconds | Integer | 카메라 켠 시간 (연결 기록 '함께한 시간(캠)', SCR-21). 2026-11-24 (화면 대조) |
| messageCount | Integer | 이 연결에서 답장까지 받은 대화 턴 수 (메시지 전송 20 · 28이 답장을 저장할 때 +1, 2026-11-23 6단계). 나중에 가린 턴(47 초기화 · 55 지우기 · 41 신고)도 센다 (2026-12-02) |
| returnCount | Integer | 자리 비운 뒤 돌아온 횟수 (`RETURN` 이벤트 수) |
| tapCount | Integer | 이번 연결에서 쓰다듬은 횟수 (21 · 22로 받은 누적값 중 가장 큰 값, 없으면 0. 2026-12-01) |
| firstMeet | Boolean | 이 연결이 이 메이트와의 첫 연결이면 true (16 `firstMeet`과 같은 기준: 이보다 앞선 연결 중 취소(`CANCELLED`)가 아닌 게 없음). 취소한 연결이면 false. 첫 만남에는 1단계 에피소드(EP.01, 50 `unlockStage` 1)가 열리므로 「새 세계관이 열렸어요」를 보여 줄 수 있다 (2026-12-01) |
| mate | Object | `id`, `name`, `illustrationUrl`(전신), `myRole` |
| episode | String | 이 연결의 장면(에피소드) 코드(`EP02`). 16 · 17 `episode`와 같은 값(연결을 시작할 때 고정한 장면). 에피소드가 없는 메이트, 장면을 고정하기 전에 시작한 연결이면 null (2026-12-01) |
| outfit | Object | 이 연결의 의상 `code` · `name` · `imageUrl`. 16 · 17 `outfit`과 같은 모양 · 같은 기준(그 장면의 의상). 의상이 없는 메이트 · 장면이거나 `episode`가 null이면 null (2026-12-01) |
| relation | Object | 친밀도 (5단계 · 2026-11-23): `stageBefore` · `stageAfter`(1~5) · `stageName`(끝난 뒤 단계 이름, 메이트마다 다름) · `stageUp` · `creditedSeconds`(이번에 인정된 시간) · `nextStageSeconds`(다음 단계까지 남은 인정 시간, 5단계면 null) · `stageProgress`(지금 단계 안에서 얼마나 왔는지 0~100, 5단계면 100. SCR-21 친밀도 막대, 2026-11-24 (화면 대조)) · `unlocked[]`(이번에 열린 것 `type`(EXPRESSION · VOICE_LINE) · `title` · `unlockStage` · `expressionName` · `assetUrl`). 이번 연결로 열린 에피소드(세계관): `firstMeet`이면 `unlockStage` 1인 것, `stageUp`이면 `stageBefore` < `unlockStage` ≤ `stageAfter`인 것 (50 `episodes[]`의 `unlockStage`, 2026-12-01) |
| referralReward | Object | 이 연결로 초대 보상(받은 사람 몫)을 받았으면 `{ "amount": 1000 }`, 아니면 null (8단계 · 2026-11-23) |
| betaFeedbackAvailable | Boolean | 오늘(0시 기준) 베타 평가(42 `RATING`)를 아직 안 했으면 true → 연결 기록 위에 평가 카드 (SCR-55, 2026-11-23) |
| closingLine | String | 마무리 한마디 (연결 끝 화면). 캐릭터 설정에 연결 종료 대사(`character_lines` CLOSING, 에피소드 시트의 '연결 종료 시')가 있으면 지금 친밀도 단계의 그 문장을 사용자 단위로 순서대로, 없으면 서버 공통 대체 문구. AI로 쓰지 않는다 (2026-11-30: LLM 완료 대사 `closing.system`을 지움, ADR 0051. 옛 공부 포기 대사 GIVE_UP은 2026-11-29 코드에서 지움) |
| closingLineAudioUrl | String | `closingLine`을 미리 녹음한 음성 파일 URL (아래 '한마디 음성'). 그 문장의 음성이 없으면 null (2026-12-01) |

#### 한마디 음성 (2026-12-01, 프론트 요청)

- 미리 만든 음성 파일을 쓴다. 연결을 끊을 때 TTS를 부르지 않는다
- 매핑: content 모듈의 `closing-voices.yml`(메이트 이름 + 문장 → 파일 경로). `closingLine`이 표의 문장과 **글자 그대로 같을 때만** URL을 준다. 그래서 닉네임이 들어간 문장, 서버 공통 대체 문구, 실험실에서 고친 문장(녹음과 달라짐)은 null
- 파일 위치: 정적 파일 공개 버킷(ADR 0016 · 0024)의 `voice/closing/<메이트 코드>/<번호>.mp3`. URL = CDN 주소(`capsule.cdn.base-url`) + 경로
- 22와 23 모두 같은 값을 준다(저장하지 않고 응답 때 `closingLine`으로 찾는다). 재생 시점(끊은 직후에만)은 프론트가 정한다
- 음성 파일은 메이트 목소리(`characters.tts_voice`, 28 '음성')로 만들어 올린 뒤 표에 줄을 더한다. 파일이 없는 문장은 표에 넣지 않는다(깨진 URL을 주지 않게)

> 2026-11-04 (호감도 최종안): 공부 시간은 호감도를 올리지 않고 레벨에만 씀. 레벨 = 자리 지킴 60분당 1 (임시, PM 확인 필요)

> 2026-11-23 (12/1 베타 3단계): `sessionId` → `connectionId`, `roomName` 삭제, `character` → `mate`. 목표 시간이 없어져 공부 포기 대사(GIVE_UP)는 나오지 않음

> 2026-11-23 (12/1 베타 5단계): `relation`을 호감도 · 레벨 → **친밀도**로 바꿈. 호감도 점수는 대화(20 · 28 응답의 `affinity`)에만 남고 연결 기록에는 안 나옴

> 2026-11-23 (12/1 베타 8단계): `referralReward` 추가 — 이 연결로 초대 보상을 받았으면 `{ "amount": 1000 }`, 아니면 null (다시 읽어도 같은 값)

> 2026-12-01 (프론트 요청): `episode` · `outfit` 추가. 기록 화면에서도 통화 때 입은 의상으로 보이게 (전엔 없어서 늘 기본 의상). 23도 같은 값

#### 친밀도 규칙 (PRD 8장, 숫자는 추천값)

- 인정 시간 = min(이번 `connectedSeconds`, 오늘(0시 기준) 남은 인정 한도). 하루 한도 2시간(7200초). 카메라를 꺼도 연결해 있는 동안 오른다

> 2026-12-01: 친밀도 인정 기준을 함께한 시간(`presentSeconds`, 카메라 켬 + 얼굴) → 연결 시간(`connectedSeconds`)으로. 21 `stageUp` 미리보기도 같음
- 그날(연결이 끝난 날, 0시 기준) 이 메이트와 대화가 한 턴도 없으면(`relation_daily.chat_turns` = 0) 이번 인정 시간은 절반
- **대화 보너스** (2026-12-02, ADR 0058): 그날 이 메이트와의 대화로 호감도가 오른 점수(`relation_logs` CHAT 합, 0~15)만큼 인정 시간을 늘린다 — 인정 시간 × (1 + 오른 점수 / 15 × 0.5), 최대 1.5배. 하루 한도 2시간 안에서. 내려간 점수는 인정 시간을 깎지 않는다. 숫자(15 · 0.5)는 확정 필요
> 2026-12-02: 대화 보너스 추가 (ADR 0058). 연결 시간이 기준이고, 대화가 좋으면 더 빨리 오른다. 21 `stageUp` 미리보기도 같은 규칙(heartbeat 시각 기준 그날 오름)
- 단계 = 누적 인정 시간 기준 1 (0) · 2 (1시간) · 3 (5시간) · 4 (15시간) · 5 (40시간). 내려가지 않고, 결제 · 확률로 오르지 않음
- 단계가 오르면 그 사이 단계의 해금 콘텐츠(`character_contents`의 `unlock_stage`)가 열림 (`user_unlocked_contents`)
- 단계 이름은 메이트의 `characters.stage_names` (없으면 null). 채린 해금 콘텐츠(표정 4 · 보이스 대사 8)는 확정 필요
- 하루 한도 · 단계 기준은 확정 필요 (베타 데이터로 조정)

json

```json
{  "connectionId": 512,  "startedAt": "2026-11-07T05:00:02Z", "endedAt": "2026-11-07T06:05:10Z", "endType": "NORMAL",  "connectedSeconds": 3300, "presentSeconds": 2880, "awaySeconds": 300, "messageCount": 18,  "returnCount": 2,  "tapCount": 12,  "firstMeet": false,  "mate": { "id": 1, "name": "채린", "illustrationUrl": "https://cdn.../chaerin/full.png", "myRole": "같은 반 친구" },  "episode": "EP02",  "outfit": { "code": "gym_uniform", "name": "체육복", "imageUrl": "https://cdn.../chaerin/outfit/v2/gym_uniform.webp" },  "relation": { "stageBefore": 2, "stageAfter": 3, "stageName": "친구", "stageUp": true, "creditedSeconds": 3300, "nextStageSeconds": 36000, "unlocked": [ { "type": "EXPRESSION", "title": "수줍은 웃음", "unlockStage": 3, "expressionName": "shy", "assetUrl": null } ] },  "closingLine": "내일도 늦으면 딸기우유 쏘는 거다. …조심히 가.",  "closingLineAudioUrl": "https://cdn.../voice/closing/chaerin/01.mp3",  "referralReward": null}
```

> ✅ **200 OK** (이미 끝난 연결도 200 + 같은 결과)

> ❌ **400** INVALID_CONNECTION_TIME (21과 같은 검사) · INVALID_REQUEST (모르는 `endType`) · **404** CONNECTION_NOT_FOUND

##### 서버가 하는 일

> 2026-12-01: 제목의 '한 트랜잭션'을 실제 순서로 고침(카드 LLM은 트랜잭션 밖에서 먼저), 4에 카드 대상(사용자가 말한 연결의 줄만)과 사용자 말이 없는 연결(취소 포함)의 줄 표시 추가

순서: ① 짧은 트랜잭션으로 연결을 읽고 받은 값을 검증한다. 틀린 요청에는 LLM을 부르지 않는다 → ② 트랜잭션 밖에서 4의 흐름 카드(LLM, 7초)와 5의 마무리 한마디를 먼저 만든다. LLM을 기다리는 동안 DB 연결을 잡지 않으려고. 아직 DB에 쓰지 않는다 → ③ 한 트랜잭션에서 연결을 잠그고 아래 1~7을 저장한다. 그사이 다른 요청(연타 · 자동 마감)이 먼저 끊었으면 만든 초안은 버리고 이미 끝난 연결의 기록을 돌려준다

1. `ended_at IS NULL`일 때만 종료 (두 번 눌러도 한 번만 정산)
2. 받은 값 검증 → 통과하면 시간 칸 저장, 이벤트로 `away_seconds`, `RETURN` 이벤트 수로 `return_count` 저장
   - > 2026-12-02: ①에서 통과한 값이 ③에서 '마지막 heartbeat보다 줄어든 값'이 되면(②를 만드는 몇 초 사이 21 heartbeat가 더 큰 연결 시간을 남김) 400으로 실패하지 않고 그 heartbeat 값으로 끊는다. 전에는 400이라 연결이 안 닫혀 바로 다시 연결하면 409 `CONNECTION_ALREADY_IN_PROGRESS`였다
3. 친밀도 정산(위 '친밀도 규칙') → `relation_daily` · `user_character_relations`(`credited_seconds` · `stage`) · `relation_settlements`(이 연결의 인정 시간 · 단계 전후) · 열린 해금 `user_unlocked_contents` (호감도는 바꾸지 않음)
4. 카드에 아직 안 넣은 줄 중 **사용자가 말한 연결의 줄만**(이번 연결 것 + 앞선 끊기에서 카드를 못 쓴 것) 흐름 카드 한 장으로 써서 `conversation_recaps`에 저장(최근 2장만 남김)하고 카드에 넣은 메시지에 `recapped_at` 표시 (2026-11-23부터 지우지 않음, 32). 카드 앞에 날짜 · 연결 시간을 붙임 (예: "11/03 55분, …"). 신고로 가린 답장 · 안전 위반 턴은 카드에 넣지 않음. 넣을 줄이 없으면 카드를 쓰지 않는다(LLM을 부르지 않음)
   - 사용자 말이 없는 연결(말 걸기 · 첫마디만 있는 연결, 취소한 연결 포함)의 줄은 카드에 넣지 않고 넣은 것으로 표시(`recapped_at`)한다. 카드가 없어도(쓸 게 없거나 카드 쓰기가 실패해도) 표시하므로 다음 카드에 섞이지 않는다 (2026-12-01. 조용한 연결마다 카드가 생기면 진짜 대화 카드가 최근 2장에서 밀려나고, 다음 카드에 첫마디가 섞이면 인사를 두 번 한 것처럼 보였다, ADR 0047 · 0053)
5. 마무리 한마디(`closingLine`, 위 응답 표: 미리 쓴 CLOSING 대사, LLM 아님)를 골라 `connections.closing_line`에 저장
6. LLM이 실패하거나 7초를 넘겨도 종료는 성공 (2026-11-06: 5초 → 7초): 카드를 못 쓰면 표시하지 않고 남김 → 다음 연결 끊기 때 그 카드에 같이 들어감. 마무리 한마디는 고정 문구
7. **초대 보상** (2026-11-23 8단계, 36 '초대 규칙'): 이 사용자가 초대 코드를 입력했고 아직 보상 전이면, 이 연결로 조건 충족(`referrals.qualified_at` · `qualified_connection_id`) → 받은 사람 1,000 · 초대한 사람 1,000(초대한 사람 보상 10명까지)

##### 취소 (`endType: CANCELLED`, 2026-11-28)

홈에서 연결을 누르면 전화 받기 연출(약 3초) 동안 이미 16으로 연결이 생긴다. 이때 사용자가 「취소」하면 프론트가 바로 22를 `CANCELLED`로 보낸다 (시간 값은 받은 그대로 검증 · 저장, 보통 모두 0).

- 연결은 끝난 것으로 저장(`end_type = CANCELLED`)해서 다른 메이트 연결이 막히지 않게 한다
- 하지 않는 것: 친밀도 정산(위 3, 단계 · 해금 · 단계 상승 알림 없음), 흐름 카드 · 완료 대사(4 · 5, `closingLine` null), 초대 보상(7)
- 카드 단계를 건너뛴다. 16이 대화에 저장한 이 연결의 첫마디 줄은 다음 종료 때 위 4의 규칙(사용자 말이 없는 연결)으로 표시된다 (2026-12-01)
- **기록에서 빠짐**: 11 홈 오늘 시간 · 마지막 메이트, 16 첫 만남 판정, 37 내 메이트(연결 수 · 시간 · 처음 만난 날 · 마지막 연결 · `recent`), 38 내 기록(연결 수 · 연결한 날 · 기간 시간 · `recent`)
- 응답: 23과 같은 모양. `relation`은 지금 단계 · 인정 0초, `closingLine` null. 23으로 다시 조회해도 같음
- 연결 시작(16)에는 LLM 호출이 없고(인사 `greeting.line`은 미리 쓴 첫마디, 2026-12-01 고침: 옛 "null") 크레딧도 깎지 않는다. 그래서 취소해도 되돌릴 것이 없다. 취소 전에 보낸 메시지(20 · 28)가 있으면 그 대화 · 크레딧은 그대로 (보통 없음)

---

##### 같이 챙길 것 2가지

- **연결 기록 조회(새로고침)는 응답에 시간 값을 다시 넣어야 함**: 새로고침하면 프론트 계산값이 사라지니까, 23은 저장된 `connectedSeconds` · `presentSeconds` · `awaySeconds` 등을 돌려줘야 연결 끝 화면을 다시 그릴 수 있음 (2026-11-03 결정, 22 · 23 응답에 넣음)
- **자동 마감 · 비정상 종료는 프론트 값이 없음**: 6시간 방치로 배치가 닫을 땐 보내줄 프론트가 없어서, 그때는 **서버가 이벤트로 직접 계산**해야 함. 그래서 이벤트로 계산하는 로직은 서버에 계속 있어야 하고, 위 2번 검증에서도 그 계산값과 크게 차이 나면 서버 값으로 바꾸는 식으로 쓰면 조작도 같이 막을 수 있음

## 23. GET /api/connections/{connectionId} — 연결 기록 조회
- 분류: 연결 기록
- 설명: 연결 기록 · 카드 다시 불러오기 (연결 끊기와 같은 응답)
- 와이어프레임: 연결 끝 화면 새로고침 · 기록에서 다시 보기
- 노션: https://app.notion.com/p/1c2b9a07e59282c4aa7c8102c2003afb

#### 설명

끝난 연결의 결과를 다시 불러옵니다. 응답은 22 '연결 끊기'와 같습니다.

#### 와이어프레임 대조

| 화면 요소 | 이 API가 하는 일 |
| --- | --- |
| 연결 끝 화면에서 새로고침 | 결과 다시 표시 |
| 자동 마감된 연결 (이어하기 409) | 마감된 결과 보여주기 |

- 테이블: `connections`, `relation_settlements` · 인증: 필요

#### [GET] /api/connections/{connectionId}

응답: 22 '연결 끊기'와 같음

> ✅ **200 OK**

> ❌ **404** CONNECTION_NOT_FOUND · **409** CONNECTION_IN_PROGRESS

> ⚠️ 새로고침해도 같은 `closingLine`이 나오려면 저장 자리가 필요함. DB 최종본에는 없으므로 `connections.closing_line` 추가하기로 함 (2026-11-03 결정, 노션 DB 반영). 연결 끊기 때 저장하고, 23은 저장된 문장을 그대로 돌려줌

## 24. POST /api/auth/logout — 로그아웃
- 분류: 인증
- 설명: 리프레시 토큰 폐기. 진행 중 연결은 유지 (재로그인 시 이어하기)
- 와이어프레임: H03 프로필 메뉴 로그아웃
- 노션: https://app.notion.com/p/d91b9a07e5928331ba210199ebe8c636

#### 설명

로그아웃합니다. Redis의 리프레시 토큰을 지우고 쿠키를 비웁니다. 진행 중인 연결은 끝내지 않아서, 다시 로그인하면 SCR-20으로 이어갈 수 있습니다.

#### 와이어프레임 대조

| 화면 요소 | 이 API가 하는 일 |
| --- | --- |
| H03 헤더 프로필 메뉴 '로그아웃' | 로그아웃 → H01 |
| H03 메뉴 '마이페이지' · '첫 방문 화면 보기' · '체험 기록 초기화' | 목업 |

- 저장: Redis · 인증: 리프레시 토큰 쿠키만 (액세스 토큰은 보지 않음. 2026-11-03: 액세스 토큰이 만료돼도 리프레시 토큰을 폐기해야 공용 시연 기기에서 다음 사람이 이전 계정으로 갱신되지 않음)

#### [POST] /api/auth/logout

> ✅ **204 No Content** · 쿠키가 없거나 이미 폐기된 토큰이어도 204 (항상 쿠키를 비움) → 프론트는 H01로

## 25. POST /api/auth/password/reset-request — 비밀번호 재설정 메일 요청
- 분류: 인증
- 설명: 이메일로 비밀번호 재설정 링크 발송. 가입 여부와 상관없이 같은 응답
- 와이어프레임: H01 로그인 폼 '비밀번호 찾기' (추가 필요)
- 노션: https://app.notion.com/p/40eb9a07e5928130ad08d117dd508bbc

> 2026-11-04: 비밀번호 찾기 추가 (25 · 26). 메일 링크 방식, 가입하지 않은 이메일도 같은 응답, 카카오 전용 계정은 대상 아님, 바꾸면 모든 기기 로그아웃

#### 설명

비밀번호를 잊은 사용자가 이메일을 넣으면, 그 주소로 비밀번호 재설정 링크를 보냅니다. 링크를 누르면 프론트의 '새 비밀번호' 페이지가 열리고, 그 페이지가 '비밀번호 재설정' API를 부릅니다.

다른 사람이 어떤 이메일이 가입했는지 알아낼 수 없도록, 가입하지 않은 이메일이나 카카오로만 가입한 계정(비밀번호 없음)이어도 같은 202를 줍니다. 이때는 메일을 보내지 않습니다.

#### 와이어프레임 대조

| 화면 요소 | 이 API가 하는 일 |
| --- | --- |
| H01 로그인 폼 '비밀번호 찾기' (추가 필요) | 이메일 입력 화면으로 |
| '재설정 메일 보내기' 버튼 | 이 API 호출 → "메일을 보냈어요. 메일함을 확인해 주세요" (가입 여부와 상관없이 같은 문구) |

> ⚠️ 현재 와이어프레임에 '비밀번호 찾기' 진입점과 이메일 입력 화면, '새 비밀번호' 페이지가 없음. 추가 필요

- 저장: Redis (재설정 토큰) · 인증: 불필요

#### [POST] /api/auth/password/reset-request

#### 🛫 Request

| 이름 | 타입 | 필수 | 설명 |
| --- | --- | --- | --- |
| email | String | O | 가입한 이메일 (서버가 소문자로 바꿈) |

```json
{ "email": "name@example.com" }
```

#### 🛬 Response

> ✅ **202 Accepted** · 본문 없음. 가입하지 않은 이메일 · 카카오 전용 계정 · 탈퇴한 계정이어도 202 (메일은 안 보냄)

> ❌ **400** INVALID_EMAIL · **429** TOO_MANY_REQUESTS (같은 이메일 1분에 1번 · 24시간에 5번, 같은 접속 주소에서 인증번호 메일(2)과 합쳐 1시간에 20번. 가입 여부와 상관없이 같은 제한)

> 2026-12-01: 같은 이메일 24시간 한도 · 접속 주소 한도 추가 (보안 리뷰, 2와 같은 이유)

#### 서버가 하는 일

1. 이메일 형식 검사, 요청 제한 (같은 이메일 1분 1번 · 24시간 5번, 같은 접속 주소 1시간 20번)
2. 비밀번호가 있는 활성 계정이면 무작위 재설정 토큰을 만들어 Redis에 보관 (유효시간 30분, 예시 · 확정 필요). 그 사용자의 이전 재설정 토큰은 지움 (마지막 링크만 유효)
3. 메일로 링크 발송: `{프론트 주소}/password/reset?token=<토큰>` (페이지 경로는 프론트와 확정 필요)
4. 계정이 없거나, 비밀번호가 없거나(카카오 전용), 탈퇴한 계정이면 아무것도 하지 않고 같은 202
5. 메일은 응답과 따로 보낸다. 그래서 응답 시간과 결과(발송 실패 포함)로 가입 여부를 알 수 없다. 발송이 실패하면 서버 로그에만 남고 응답은 그대로 202

#### 프론트 참고

- 링크로 열리는 페이지는 주소의 `token`을 읽어 '비밀번호 재설정' API에 그대로 보냄
- 메일이 안 왔을 때를 대비해 스팸함 확인 안내를 같이 보여 주면 좋음

## 26. POST /api/auth/password/reset — 비밀번호 재설정
- 분류: 인증
- 설명: 메일 링크의 토큰과 새 비밀번호로 변경. 바꾸면 모든 기기에서 로그아웃
- 와이어프레임: '새 비밀번호' 페이지 (추가 필요)
- 노션: https://app.notion.com/p/40eb9a07e592812492d1d69352fcce68

#### 설명

재설정 메일의 링크로 열린 페이지에서 새 비밀번호를 받아 바꿉니다. 토큰은 한 번만 쓸 수 있습니다. 비밀번호가 바뀌면 그 계정의 리프레시 토큰을 모두 무효로 만들어서, 다른 기기도 토큰 갱신이 안 되고 다시 로그인해야 합니다. 이미 받은 액세스 토큰은 만료될 때까지(최대 30분) 그대로 쓰입니다. 이 API는 로그인 토큰을 주지 않으므로, 바꾼 뒤 프론트는 로그인 화면(H01)으로 보냅니다.

#### 와이어프레임 대조

| 화면 요소 | 이 API가 하는 일 |
| --- | --- |
| '새 비밀번호' (8자 이상) | `newPassword` |
| '새 비밀번호 확인' | 프론트에서만 일치 검사, 서버로 안 보냄 |
| '비밀번호 바꾸기' 버튼 | 변경 → "비밀번호를 바꿨어요. 다시 로그인해 주세요" → H01 |

- 저장: `users` (bcrypt 해시), Redis (재설정 토큰 · 리프레시 토큰 폐기) · 인증: 불필요

#### [POST] /api/auth/password/reset

#### 🛫 Request

| 이름 | 타입 | 필수 | 설명 |
| --- | --- | --- | --- |
| token | String | O | 재설정 링크 주소의 `token` 값 |
| newPassword | String | O | 회원가입과 같은 규칙: 8자 이상, 72바이트 이하. 벗어나면 INVALID_PASSWORD |

```json
{ "token": "pr_3kX9...", "newPassword": "newpass1234" }
```

#### 🛬 Response

> ✅ **204 No Content** → 프론트는 H01(로그인)로

> ❌ **400** INVALID_PASSWORD · RESET_TOKEN_INVALID (만료됐거나 이미 썼거나 없는 토큰, 더 새 링크를 받은 경우, 그사이 탈퇴한 계정. "링크가 만료됐어요. 다시 요청해 주세요")

#### 서버가 하는 일

1. 비밀번호 규칙 검사 (틀리면 토큰은 쓰지 않은 채로 400. 다시 입력 가능)
2. 토큰을 꺼내면서 지움 (한 번만 사용). 없으면 400 RESET_TOKEN_INVALID
3. 비밀번호를 bcrypt로 바꾸고, 로그인 실패 잠금을 풀고, 그 사용자의 리프레시 토큰을 모두 폐기

## 27. DELETE /api/me — 회원 탈퇴
- 분류: 인증
- 설명: 소프트 삭제. 개인정보를 비우고 대화 · 기억을 지운 뒤 모든 기기 로그아웃. 진행 중 연결이 있으면 거절
- 와이어프레임: 마이페이지 '회원 탈퇴' (추가 필요)
- 노션: https://app.notion.com/p/40fb9a07e592813bb828d6221ebd26ca

> 2026-11-05: 회원 탈퇴 추가. DB 최종본의 탈퇴 원칙(소프트 삭제, `users` 행은 남기고 개인정보만 비움)을 API로

#### 설명

탈퇴합니다. `users` 행은 남기고(연결 기록 · 친밀도 기록이 이 행을 가리킴) 이메일 · 비밀번호 · 닉네임을 비웁니다. 사용자가 직접 말한 내용(메이트와의 대화 · 기억)은 지웁니다. 같은 이메일이나 같은 카카오 계정으로 다시 가입하면 새 계정이 되고, 이전 기록은 이어지지 않습니다.

리프레시 토큰을 모두 폐기해서 다른 기기도 토큰 갱신이 안 됩니다. 이미 받은 액세스 토큰은 만료될 때까지(최대 30분) 남지만, 탈퇴한 계정이라 내 정보 조회 등은 401이 됩니다. 프론트는 갖고 있던 토큰을 버리고 H01로 보냅니다.

#### 와이어프레임 대조

| 화면 요소 | 이 API가 하는 일 |
| --- | --- |
| 마이페이지 '회원 탈퇴' (추가 필요) | 확인 창("메이트와의 대화 · 기억이 모두 지워져요") → 이 API → H01 |

> ⚠️ 현재 와이어프레임에 탈퇴 진입점과 확인 창이 없음 (H03 '마이페이지'가 목업). 추가 필요

- 저장: `users` (개인정보 비움 · `withdrawn_at`), `user_social_accounts` · `user_memories` · `conversations`(+ `chat_messages` · `conversation_recaps`) · `character_memories` 삭제, Redis (리프레시 토큰 폐기) · 인증: 필요

#### [DELETE] /api/me

본문 없음.

> ⚠️ 비밀번호 다시 입력 · 탈퇴 사유 수집은 하지 않음 (확정 필요)

#### 🛬 Response

> ✅ **204 No Content** · 리프레시 토큰 쿠키를 비움 → 프론트는 토큰을 버리고 H01로. 이미 탈퇴한 계정이어도 204

> ❌ **409** CONNECTION_IN_PROGRESS (진행 중 연결이 있음. "연결을 끊은 뒤 탈퇴할 수 있어요" → 이어하기 후 연결 끊기)

#### 서버가 하는 일 (한 트랜잭션)

1. 진행 중 연결이 있으면 409. 연결이 남아 있으면 자동 마감이 탈퇴 뒤에 정산 · 대화 카드를 다시 만들기 때문
2. `users`: `withdrawn_at = now()`, `email` · `password` NULL, `nickname`은 '탈퇴한 사용자'(NOT NULL이라 고정 문구), `avatar_id` · `profile_image_url` NULL
3. `user_social_accounts` 행 삭제 (같은 소셜 계정으로 재가입 가능)
4. `user_memories` 삭제, `conversations`(대화 원문 · 흐름 카드는 CASCADE) · `character_memories` 삭제
5. 남기는 것: `user_terms`(동의 기록), `connections` · `connection_events`, `user_character_relations` · `relation_logs` · `relation_settlements` · `user_unlocked_*`, `llm_usages`. 모두 개인을 알아볼 내용이 없는 기록
6. 커밋 뒤 그 사용자의 리프레시 토큰을 모두 폐기 (비밀번호 재설정과 같은 방식)

- 카카오 연결 끊기(카카오 unlink API)는 하지 않음. 카카오 토큰을 저장하지 않아서 서버가 부를 수 없음 (어드민 키 방식으로 할지 확정 필요)
- 재가입 제한 기간 없음 (확정 필요)

## 28. POST /api/connections/{connectionId}/messages/stream — 메시지 전송 (스트리밍)
- 분류: 대화
- 설명: 20번과 같은 대화를 답장 글자가 만들어지는 대로 받음 (SSE). 마지막에 20번 응답 전체
- 와이어프레임: SCR-17 채팅 패널
- 노션: https://app.notion.com/p/40fb9a07e59281379743f96f0b9eb322

> 2026-11-05: 추가. 20번은 답장이 다 만들어질 때까지(1~3초) 아무것도 안 보여서 느리게 느껴짐. 첫 글자가 보이는 시간을 줄이려고 같은 대화를 흘려 보내는 API를 따로 둠. 20번은 그대로 (프론트가 옮기는 동안 둘 다 씀)

#### 한 줄 요약

요청 · 검증 · 저장 · 호감도 · 재전송 규칙은 **20번과 같습니다.** 다른 점은 응답이 한 번에 오지 않고 SSE(`text/event-stream`) 이벤트로 나눠 온다는 것뿐입니다: 답장 글자가 생길 때마다 `reply`, 끝나면 20번 응답 전체를 담은 `done` 한 번.

#### 와이어프레임 대조

| 화면 요소 | 이 API가 하는 일 |
| --- | --- |
| SCR-17 메이트 말풍선 · '입력 중…' | `reply` 이벤트가 올 때마다 말풍선 글 · 지문을 바꿔 씀. 첫 `reply` 전까지 '입력 중…' |
| 메이트 Live2D 표정 | 음성이 켜진 턴은 `audio`의 `expression`(재생하는 조각의 문장 표정), 아니면 `done`의 `lines` (2026-12-01, 옛: `done`의 `expression` 하나) |

- 테이블: 20번과 같음 · 인증: 필요

#### [POST] /api/connections/{connectionId}/messages/stream

#### 🛫 Request

20번과 같음 (`requestId` · `characterId` · `content` · `inputType` · `mode` · `tts`). 대화 모드 · 크레딧 · 안전 규칙과 에러(403 CHAT_SUSPENDED · 409 CREDIT_INSUFFICIENT)도 20번과 같고, `done`에 `mode` · `charged` · `credits` · `safety`가 들어감 (2026-11-23). `Accept: text/event-stream, application/json`을 보냄 (둘 다: 스트림을 열기 전 오류는 JSON이라 `text/event-stream`만 보내면 에러 응답을 못 받음).

#### 🛬 Response

> ✅ **200 OK** · `Content-Type: text/event-stream`. 이벤트 두 종류(+ 오류)가 이 순서로 옴. 음성이 켜진 턴은 `audio` · `audio_end`가 섞여 옴 (아래 '음성')

| 이벤트 | 몇 번 | data |
| --- | --- | --- |
| `reply` | 0번 이상 | `{"content": "지금까지 만들어진 답장", "narration": "지금까지의 지문"}`. 둘 다 **지금까지의 글 전체**(조각이 아님). 받을 때마다 말풍선 글 · 지문을 이 값으로 바꿈. 2026-11-30 (ADR 0050)부터 **대사가 먼저 오고 지문은 뒤에 채워짐**: 처음 몇 번은 `narration`이 null이다가 대사가 다 온 뒤 늘어남 (전엔 지문이 먼저라 `content`가 `""`인 이벤트가 있었음). `narration`은 20 `narration`과 같고 없으면 null (2026-11-29). 지문 턴이 아니면(20 `narration`) 끝까지 null (2026-12-01) |
| `audio` | 0번 이상 | 음성 조각 `{"seq": 0, "format": "mp3", "data": "<base64>", "expression": {"name", "file"}}`. `seq` 순서대로 이어 붙여 재생. `reply` · `done` 사이사이와 `done` 뒤에도 옴 (2026-11-24). `expression`은 이 조각이 읽는 문장의 표정(20 `lines`): 이 조각을 재생하기 시작할 때 켠다. null이면 앞 표정 그대로 (2026-12-01) |
| `audio_end` | 0 또는 1번, 맨 마지막 | `{"chunks": 12, "complete": true}`. 음성이 켜진 턴(`done.voice` true)에만. `complete` false면 음성이 중간에 끊김 (글은 `done` 그대로). 음성을 준비하지 못한 턴은 `{"chunks": 0, "complete": false}` (2026-12-01) |
| `done` | 1번 (음성이 켜진 턴은 뒤에 `audio` · `audio_end`가 더 옴) | 20번 응답과 같은 JSON. `content`가 최종 답장이라 말풍선을 이 값으로 확정 (마지막 `reply`와 조금 다를 수 있음: 말에 섞인 `*…*` 지문을 떼고, 줄바꿈을 공백으로, 앞뒤 공백 정리. 2026-12-01 고침: 옛 "따옴표 정리"는 하지 않음). 표정 · 호감도 · 배경(`background`, 2026-11-23)도 여기서 |
| `error` | `done` 대신 1번 | 공통 에러 모양 `{"success": false, "code", "message", "detail"}`. 스트림을 연 뒤에 생긴 오류만 (예: 답하는 사이 연결이 끝남 → `CONNECTION_ENDED`) |

> 2026-12-01: `reply`의 지문 턴(20 `narration`), `done`과 마지막 `reply`의 차이를 코드대로 고침. 예시의 지문을 지금 정의(속마음 · 처한 상황)로, 대사가 지문보다 먼저 오는 순서로

```
event: reply
data: {"content":"딸기우유? …사 오면,","narration":null}

event: reply
data: {"content":"딸기우유? …사 오면, 생각해 볼게.","narration":null}

event: reply
data: {"content":"딸기우유? …사 오면, 생각해 볼게.","narration":"딸기우유 얘기가 나오니 괜히 기분이 풀린다."}

event: done
data: {"requestId":"9c3a...","characterId":4,"content":"딸기우유? …사 오면, 생각해 볼게.","narration":"딸기우유 얘기가 나오니 괜히 기분이 풀린다.","emotion":"웃음","motion":null,"expression":{"name":"웃음","file":"…"},"affinity":{"delta":0,"points":50,"stage":1,"stageName":"처음 만남","level":1,"levelUp":false},"fallback":false,"audioBase64":null}
```

> ❌ 스트림을 열기 전 오류는 20번과 같은 **보통 JSON 에러 응답**(HTTP 상태 그대로): **400** EMPTY_MESSAGE · INVALID_REQUEST · CHARACTER_NOT_IN_SESSION · **404** CONNECTION_NOT_FOUND · **409** CONNECTION_ENDED · **429** TOO_MANY_REQUESTS (20번과 횟수를 같이 셈) · DAILY_CHAT_LIMIT (20 '하루 상한')

#### 서버가 하는 일

20번 '서버가 하는 일'과 같고, 3번(LLM)을 스트리밍으로 부르면서 답장 글을 `reply`로 보낸다. 다른 점은 대체 대사 기준뿐이다:

- **첫 글자를 7초 안에 못 보내면** 대체 대사 + `fallback: true` (`reply` 없이 `done`만). 20번의 "7초 넘으면 대체"와 같은 시간 (2026-11-06: 5초 → 7초)
  - > 2026-12-02: 단, 7초 안에 LLM이 글을 보내기 시작했으면(후보 a를 받는 중이라 화면엔 아직 없음, ADR 0057) 대체 대사로 바꾸지 않고 끝까지 기다린다. 화면 글은 a를 다 받은 뒤에 나가서 첫 글자가 7초를 넘기는 일이 잦았고, 그때마다 다 써 가던 답을 버리고 "잠깐 못 들었어" 대체 대사가 나갔다(다시 연결한 첫 턴들에서 연달아). LLM이 7초 동안 아무 글도 안 보내면 지금처럼 대체 대사. 여기서 '글'은 LLM이 보낸 첫 조각이다(숨긴 칸 · JSON 칸 이름 포함). 그래서 대체 대사는 사실상 LLM 첫 응답이 7초를 넘길 때만 나가고, 그 뒤엔 LLM HTTP 한도(30초)까지 기다린다
- **첫 글자를 보낸 뒤에는 끝까지 기다린다** (이미 보인 글을 대체 대사로 바꾸지 않으려고). 그래도 중간에 실패하면 `done`이 대체 대사(`fallback: true`)로 옴 → 말풍선을 `done.content`로 바꿈
- 같은 `requestId`를 다시 보내면 저장된 답장을 `done` 한 번으로 (20번 재전송 규칙과 같음: `affinity.delta` 0, 감정 · 동작 · 표정 null)

#### 규칙

- 답 길이는 20번과 같음
- 프론트는 `EventSource`가 아니라 `fetch`로 부른다 (`EventSource`는 POST · 헤더를 못 보냄). 응답 본문을 읽으면서 빈 줄로 이벤트를 나눔
- 연결이 끊기면 같은 `requestId`로 다시 보냄 (20번이든 28번이든). 이미 답했으면 `done`(28) 또는 보통 응답(20)으로 저장된 답장이 옴

#### 음성 (TTS, 2026-11-24, ADR 0034)

메이트 답장을 글자가 만들어지는 대로 음성으로 바꿔 `audio` 조각으로 흘려 보낸다. 답장을 다 기다리지 않아 첫 소리가 빨리 난다.

- 켜지는 조건: 요청 `tts: true` + 설정 `voiceEnabled`(29) true + 크레딧이 이번 턴 비용(보이스 20, 고급 모드면 합쳐 50) 이상. 하나라도 아니면 음성 없이 글만 (에러 아님, 33 '그 기능만 멈춤')
- `done`에 `voice`(Boolean): 이번 턴에 음성을 보냈는지. true면 마지막에 `audio_end`가 옴
- 자르는 단위: 문장 끝(`.` `!` `?` `…` `~` 줄바꿈)마다 TTS에 넘긴다. 첫 조각은 빨리 소리를 내려고 쉼표에서도 자름. 조각 순서는 `seq`로 지킨다
- 읽기용 정리: 음성으로 보낼 때만 소리로 읽으면 어색한 것을 뺀다. 괄호 · 별표 지문(`(한숨)` `*웃음*`), 이모지, 자음 · 모음만 있는 말(`ㅋㅋ` `ㅠㅠ`), 늘이는 `~`, 겹친 부호(`!!` → `!`), 꺾쇠(`「」`)는 글자만 남김. 글(`reply` · `done`)은 그대로. 다 빼고 남는 게 없는 조각은 음성을 만들지 않음 (2026-11-24)
- 대체 대사 · 안전 경고 턴도 음성을 보내지만 크레딧은 깎지 않음. 보이스 20은 LLM 답장이 성공한 턴만 (`charged`에 합쳐 나옴: 보이스 20 · 고급 30 · 둘 다 50, 같은 `requestId`는 한 번만)
- **음성이 끝까지 못 나가면 보이스 20을 돌려준다** (2026-12-01, ADR 0056): `audio_end.complete`가 false이거나 `chunks`가 0인 턴(공급자 오류 · 동시 요청 자리 없음 · 중간에 끊김 · 음성 준비 실패 · 읽을 말이 없는 답)에서 보이스 몫을 깎았으면, 그 턴이 끝날 때 34 내역에 `REFUND`(+20, "보이스 환불 · 메이트 이름")로 돌려준다. 사라지지 않는 크레딧. 같은 `requestId`는 한 번만. `done.charged`는 이미 보낸 값이라 그대로다(33 · 34로 확인)
- 같은 `requestId` 재전송은 음성 없이 `done`만 (`voice` false)
- 음성 공급자는 메이트마다 고른다 (2026-11-30, ADR 0046): 메이트 데이터의 모델(`characters.tts_model`)이 공급자를 정한다. `eleven_`로 시작하면 ElevenLabs, 그 밖(`gpt-4o-mini-tts` · `tts-1` 등)은 OpenAI. 모델이 비었으면 운영 설정의 기본 공급자 (`capsule.tts.provider`: `fake` · `openai` · `elevenlabs`). 기본은 가짜 음성(무음 조각)이라 비용이 들지 않음. 공급자가 달라도 API · 프론트는 그대로 (`audio`는 늘 mp3)
- 메이트별 목소리 · 모델 · 말투 지시는 메이트 데이터(`characters.tts_voice` · `tts_model` · `tts_instructions`, 2026-11-25, ADR 0036). ElevenLabs면 `tts_voice` = 목소리 ID, `tts_model` = 모델 ID(예: `eleven_v4_turbo`), 말투 지시는 쓰지 않음. 메이트 모델의 공급자 키가 서버에 없으면 메이트 칸을 무시하고 기본 공급자의 기본 목소리. 목소리만 비었으면 그 공급자의 기본 목소리. 31의 `voiceSampleUrl`은 같은 값으로 만든 샘플이라 대화 목소리와 같음. 비어 있으면 운영 설정 기본값. 메이트별로 어떤 목소리를 쓸지는 확정 필요 (J-10)
- 목소리 태그 (2026-11-30, ADR 0045 · 0050): 메이트 답에는 화면에 안 나가는 말투 · 소리 칸이 있다(표정 칸처럼). 구조화 출력이라 메이트 설정(`character_profiles.voice`)에 있는 태그(예: ElevenLabs `[whispers]` · `[chuckles]`)나 빈 값만 고를 수 있고(LLM이 목록 밖을 쓸 수 없음), 서버는 그 태그를 음성에만 붙인다: 말투 태그는 그 답의 모든 문장 앞에, 소리 태그는 첫 문장 앞에만. 목록 밖 이름 · 줄 없음 · 대체 대사는 태그 없음(평소 목소리). 태그를 읽는 모델(ElevenLabs v3 · v4)에만 붙인다. 19 반응 대사 음성도 같은 규칙(한 문장이라 말투 · 소리 둘 다 앞에). 글(`reply` · `done`)과 응답 칸은 그대로. 대사 속 대괄호는 지금처럼 음성에서 뺀다 (사용자 말을 따라 한 `[sings]`가 태그로 먹히지 않게)
- `error`가 오면 음성도 멈춘다: 그 뒤로 `audio` · `audio_end`는 오지 않음. 사용자가 연결을 끊어도 남은 음성은 만들지 않음 (글은 끝까지 만들어 저장)
- 20번(스트리밍 아님)은 음성을 주지 않는다: `tts`를 무시하고 `audioBase64`는 늘 null. 음성은 28로
- 프론트 재생: `audio` 조각을 MediaSource(`audio/mpeg`)에 이어 붙이거나, 모아서 한 번에 재생. 사용자가 말을 시작하면 재생을 멈춤

```
event: reply
data: {"content":"딸기우유?","narration":null}

event: reply
data: {"content":"딸기우유? …사 오면,","narration":null}

event: audio
data: {"seq":0,"format":"mp3","data":"SUQzBAAAAA...","expression":{"name":"웃음","file":"…"}}

event: done
data: {"requestId":"9c3a...", ..., "lines":[{"content":"딸기우유? …사 오면,","emotion":"웃음",...},{"content":"생각해 볼게.","emotion":"수줍음",...}], "voice":true, "charged":20}

event: audio
data: {"seq":1,"format":"mp3","data":"//uQxAAAAA...","expression":{"name":"수줍음","file":"…"}}

event: audio_end
data: {"chunks":2,"complete":true}
```

## 29. GET /api/me/settings — 설정 조회
- 분류: 온보딩 · 홈
- 설명: 계정 설정 모달의 설정 탭. 저장한 적 없는 값은 기본값으로 채움
- 와이어프레임: SCR-28 설정 탭

> 2026-11-23 (12/1 베타): 설정 조회 추가

#### 설명

설정 탭에 띄울 값입니다. 서버에 저장하는 설정 7개만 돌려주고, 저장한 적 없는 키는 기본값으로 채웁니다. 마이크 · 카메라 기기와 단축키는 브라우저에 저장하므로 여기 없습니다.

- 테이블: `users.settings` (jsonb) · 인증: 필요

#### [GET] /api/me/settings

#### 🛬 Response

| 이름 | 타입 | 값 (기본값) |
| --- | --- | --- |
| talkFrequency | String | `QUIET` / `SOMETIMES` / `OFTEN` (`SOMETIMES`) — 말 걸기 빈도 |
| voiceEnabled | Boolean | (true) — 메이트 음성. 끄면 크레딧이 들지 않음 |
| voiceVolume | Integer | 0~100 (70) |
| voiceSpeed | String | `SLOW` / `NORMAL` / `FAST` (`NORMAL`) |
| pipBubble | Boolean | (true) — PIP 말풍선 |
| defaultMode | String | `BASIC` / `ADVANCED` (`BASIC`) — 대화 모드 기본값 |
| pipSize | String | `S` / `M` / `L` (`M`) |

```json
{ "talkFrequency": "SOMETIMES", "voiceEnabled": true, "voiceVolume": 70, "voiceSpeed": "NORMAL", "pipBubble": true, "defaultMode": "BASIC", "pipSize": "M" }
```

> ✅ **200 OK**

## 30. PATCH /api/me/settings — 설정 변경
- 분류: 온보딩 · 홈
- 설명: 보낸 키만 바꾸고 전체 설정을 돌려줌
- 와이어프레임: SCR-28 설정 탭

> 2026-11-23 (12/1 베타): 설정 변경 추가

- 테이블: `users.settings` (jsonb) · 인증: 필요

#### [PATCH] /api/me/settings

#### 🛫 Request

29번 Response의 키 중 바꿀 것만 보낸다. 모르는 키도 INVALID_SETTINGS (오타를 조용히 넘기지 않음). `null`은 기본값으로 되돌림

```json
{ "voiceEnabled": false }
```

#### 🛬 Response

29번과 같은 형태 (바꾼 뒤 전체 설정)

> ✅ **200 OK**

> ❌ **400** INVALID_SETTINGS (모르는 키 · 허용 값 밖 · 타입 틀림)

## 31. GET /api/mates/{mateId} — 메이트 상세 조회
- 분류: 온보딩 · 홈
- 설명: 메이트 상세 화면. 움직이는 미리보기 · 일러스트 · 세계관 · 내 역할 · 인트로 · 연결하기
- 와이어프레임: SCR-13 메이트 상세

> 2026-11-23 (12/1 베타): 메이트 상세 추가 (12 스터디룸 상세를 대체할 화면). 메이트 = 캐릭터(`characters`), `mateId` = 캐릭터 id

#### 설명

왼쪽은 Live2D 미리보기, 오른쪽은 일러스트 · 세계관 · 내 역할 · 인트로와 '연결하기' 버튼입니다. 준비 중 메이트(`comingSoon`)도 조회는 되고, 프론트는 연결 버튼을 막습니다.

#### 와이어프레임 대조

| 화면 요소 | 응답 필드 |
| --- | --- |
| SCR-13 Live2D 미리보기 (마우스 따라보기) | `model` |
| SCR-13 '목소리 듣기' | `voiceSampleUrl` |
| SCR-13 이름 · 한 줄 소개 · 연령 등급 배지 · 해시태그 | `name`, `oneLiner`, `ageRating`, `hashtags` |
| SCR-13 세로 일러스트 | `illustrationUrl` |
| SCR-13 세계관 · 내 역할 · 인트로 | `world`, `myRole`, `intro` |
| SCR-13 '연결하기' | `comingSoon`이면 막음. 이전 대화가 있으면 같은 대화방으로 이어짐 (`hasConversation`) |

> 2026-11-23 (12/1 베타 6단계): `hasConversation` 추가

- 테이블: `characters`, `live2d_models`, `conversations` · `chat_messages`(대화가 있는지) · 인증: 필요

#### [GET] /api/mates/{mateId}

#### 🛬 Response

| 이름 | 타입 | 설명 |
| --- | --- | --- |
| id | Long | 메이트 id (= 캐릭터 id) |
| name | String | 이름 |
| oneLiner | String | 한 줄 소개 (30자 안팎). 없으면 null |
| ageRating | String | `ALL`(전연령) / `ADULT`(19세 이상) |
| hashtags | Array | 해시태그 (순서대로 표시). 없으면 `[]` |
| illustrationUrl | String | 세로 일러스트(원화). 없으면 null |
| voiceSampleUrl | String | '목소리 듣기' mp3. 없으면 null |
| world | String | 캐릭터 · 세계관 설명. 없으면 null |
| myRole | String | 내 역할 (예: "당신은 채린의 같은 반 친구예요"). 없으면 null |
| intro | String | 인트로 ('왜 지금 나랑 같이 있는지'가 드러나는 첫 상황). 없으면 null |
| model | Object | `format`, `modelJsonUrl`, `scale`, `offsetX`, `offsetY`, `engineUrl` · `playerUrl` · `reactionsUrl`(Aliving2D 엔진 · 플레이어 · 반응표 스크립트, CUBISM이거나 없으면 null, 2026-11-25) (9번 아바타 `model`과 같은 모양) |
| comingSoon | Boolean | 준비 중 메이트면 true → 연결 버튼 막기 |
| hasConversation | Boolean | 이 메이트와 나눈 대화가 하나라도 있으면 true → 같은 대화방으로 이어서 연결 (32로 이전 대화를 불러옴). 19 반응 대사 · 16 첫마디만 있으면 false (답장을 받은 적 없는 대화방, 2026-11-30 ADR 0047) |

```json
{
  "id": 1, "name": "채린", "oneLiner": "담임이 정해 준 방과 후 짝꿍", "ageRating": "ALL", "hashtags": ["쌀쌀맞음", "자존심", "속은 다정함"],
  "illustrationUrl": "https://cdn.../chaerin/full.png", "voiceSampleUrl": "https://cdn.../chaerin/sample.mp3",
  "world": "채린은 같은 반의 조용하지만 다정한 친구예요...", "myRole": "당신은 채린의 같은 반 친구예요", "intro": "방과 후 텅 빈 교실, 둘만 남았다.",
  "model": { "format": "CUBISM", "modelJsonUrl": "https://cdn.../chaerin/v3/chaerin.model3.json", "scale": 1.0, "offsetX": 0, "offsetY": 12 },
  "comingSoon": false,
  "hasConversation": true
}
```

> ✅ **200 OK**

> ❌ **404** MATE_NOT_FOUND (없거나 비활성 메이트)

- 채린 · 남학생의 화면 문구(한 줄 소개 · 해시태그 · 세계관 · 내 역할 · 인트로 · 이미지 · 목소리)는 확정 필요 (PM · 디자이너가 전달). 위 예시는 노션 기획 초안

## 32. GET /api/mates/{mateId}/messages — 대화방 기록
- 분류: 연결
- 설명: 채팅 패널. 이 메이트와 나눈 대화를 이전 연결까지 최신순으로
- 와이어프레임: SCR-17 채팅 패널

> 2026-11-23 (12/1 베타 6단계): 대화방 기록 추가. 연결이 끝나도 메시지를 지우지 않는다 (예전에는 요약 카드에 넣고 지움)

#### 설명

메이트 하나 = 대화방 하나(`conversations`)입니다. 연결을 끊었다가 다시 연결해도 같은 대화방이라, 채팅 패널을 열 때 이전 대화를 불러옵니다. 답장을 못 받은 사용자 말(답하는 사이 연결이 끝남)은 저장하지 않으므로 나오지 않습니다. 메이트가 먼저 한 말(16 첫마디 · 19 상태 반응 대사: 말 걸기 · 자리 비움 · 복귀)도 메이트 줄로 나옵니다. `trigger`로 보통 답장과 구분합니다 (2026-12-01, 승희 확정. 옛: 이 목록에서 뺌). 지운 메시지(55)는 나오지 않습니다.

> 2026-12-01: 먼저 한 말을 목록에 넣고 `messageId` · `trigger` 칸 추가. 메시지 지우기(55)

- 테이블: `conversations`, `chat_messages` · 인증: 필요

#### [GET] /api/mates/{mateId}/messages?cursor=&size=

#### 🛫 Query

| 이름 | 타입 | 필수 | 설명 |
| --- | --- | --- | --- |
| cursor | String | X | 앞 응답의 `nextCursor`. 없으면 가장 최근부터 |
| size | Integer | X | 기본 20, 최대 50. 범위 밖이면 400 INVALID_REQUEST |

#### 🛬 Response

| 이름 | 타입 | 설명 |
| --- | --- | --- |
| messages | Array | 최신순. `messageId`(55로 지울 때 씀, 2026-12-01) · `requestId`(사용자 말과 그 답장이 같은 값) · `sender`(`USER` · `MATE`) · `trigger`(메이트가 먼저 한 말이면 `GREETING` · `IDLE` · `AWAY` · `AWAY_2` · `RETURN`, 보통 말 · 답장은 null, 2026-12-01) · `content` · `narration`(메이트 답장의 지문, 20과 같음. 사용자 말은 null, 2026-11-29) · `inputType` · `rating` · `createdAt` · `connectionId` |
| nextCursor | String | 더 이전 대화가 있으면 다음 요청에 넣는 값. 없으면 null |

- `inputType`(TEXT · QUICK · VOICE): 사용자 말에만 있음(메이트 답장은 null). 2026-11-23 전에 저장된 말은 null
- `rating`(UP · DOWN · null): 메이트 답장에 내가 남긴 평가(40). 사용자 말은 늘 null
- 신고(41)한 답장 · 지운 메시지(55)는 빠진다 (2026-11-23 · 2026-12-01)

```json
{
  "messages": [
    { "messageId": 1043, "requestId": "7c1e2f0a-...", "sender": "MATE", "trigger": null, "content": "또 마감이야? 끝나면 나한테 자랑해.", "narration": "화면 너머로 작게 한숨 쉬는 소리가 들린다.", "inputType": null, "rating": null, "createdAt": "2026-12-01T12:10:02Z", "connectionId": 812 },
    { "messageId": 1042, "requestId": "7c1e2f0a-...", "sender": "USER", "trigger": null, "content": "오늘 마감 있어서 좀 바빠", "narration": null, "inputType": null, "rating": null, "createdAt": "2026-12-01T12:10:00Z", "connectionId": 812 },
    { "messageId": 1040, "requestId": "0b9d41c2-...", "sender": "MATE", "trigger": "IDLE", "content": "…야, 아직 있어? 조용하길래.", "narration": null, "inputType": null, "rating": null, "createdAt": "2026-12-01T12:08:30Z", "connectionId": 812 }
  ],
  "nextCursor": "1042"
}
```

> ✅ **200 OK** (대화가 없으면 `messages: []`)

> ❌ **400** INVALID_REQUEST (size · cursor 형식) · **404** MATE_NOT_FOUND (없거나 비활성 메이트)

## 33. GET /api/credits — 내 크레딧
- 분류: 크레딧
- 설명: 크레딧 화면 위쪽 요약 (오늘 남은 · 오늘 쓴 · 초대로 받은)
- 와이어프레임: SCR-30 크레딧

> 2026-11-23 (12/1 베타 7단계): 크레딧 추가 (ADR 0031)

#### 크레딧 규칙 (PRD · 노션 '기능 추가')

- 두 종류: **출석분**(하루 1,500, 받은 다음 날 오전 5시에 남은 만큼 사라짐) · **초대분**(친구 초대 보상 1,000, 사라지지 않음)
- (2026-11-29, ADR 0049) 세 번째 종류 **운영 지급분**: 운영자가 관리용 API(`POST /internal/credit/business-grants`)로 넣어 주는 크레딧. 사라지지 않음. 누가 · 왜 줬는지는 `credit_business_grants`에 남음
- 출석분은 홈 버튼(53)을 눌러야 받는다 (출석 규칙은 52). 지난 출석분 소멸은 배치 없이, 그 사용자의 크레딧을 읽거나 쓸 때 처리한다 (8 내 정보 · 16 연결 시작 · 33 · 34 · 53 · 차감). 하루 = 0시 KST, 출석분 소멸만 다음 날 오전 5시 KST
- 그래서 0시 ~ 오전 5시에는 어제 출석분(오전 5시까지)과 오늘 출석분(53을 눌렀으면)이 같이 있을 수 있다. `attendanceRemaining`은 둘의 합
- 쓸 때는 출석분부터, 출석분끼리는 먼저 사라지는 것부터

> 2026-12-01: 하루 = 0시로 바꾸면서 출석분 소멸은 '받은 다음 날 오전 5시'로 따로 둠 (성욱)
- 차감: 보이스 대화 20 · 고급 모드 30 · 둘 다 50. 내역 문구는 `고급 모드 · 채린` · `보이스 대화 · 채린` · `고급 모드 · 보이스 대화 · 채린` (화면 SCR-30과 같게, 2026-11-24 (화면 대조)). 답장이 성공한 뒤에만, 같은 요청(`requestId`)은 한 번만. 모자라면 차감하지 않고 그 기능만 멈춤(기본 채팅은 계속). 고급 모드는 20 · 28의 `mode: ADVANCED` (2026-11-23), 보이스는 28의 `tts: true` (2026-11-24, 28 '음성')와 19의 `tts: true` (말 걸기 등 반응 대사 음성, 2026-11-25, 19 '음성'). 둘 다면 한 줄("고급 모드 · 보이스 대화 · 채린" 50)로
- 탈퇴해도 크레딧 행은 남김 (지표)

> 2026-11-29: 크레딧을 그날 처음 읽을 때 자동으로 주던 출석분을 53 버튼으로 옮김 (자동 지급 없음. 둘 다 있으면 하루 두 번 받을 수 있어서)

#### 설명

- 테이블: `credit_grants`, `credit_ledger` · 인증: 필요

#### [GET] /api/credits

#### 🛬 Response — `Credits` + 아래

`Credits` (8 · 16 · 33이 같은 모양)

| 이름 | 타입 | 설명 |
| --- | --- | --- |
| todayRemaining | Integer | 지금 쓸 수 있는 양 = 출석분 + 초대분 + 운영 지급분 |
| attendanceRemaining | Integer | 오늘 출석분 남은 양 |
| attendanceExpiresAt | String | 출석분이 사라지는 시각. 남은 출석분 중 가장 먼저 사라지는 것의 시각(받은 다음 날 오전 5시). 남은 출석분이 없으면 지금 받으면 사라질 시각(내일 오전 5시) |
| inviteBalance | Integer | 초대분 남은 양 |
| low | Boolean | `todayRemaining` < 100 (SCR-34) |
| exhausted | Boolean | `todayRemaining` = 0 (SCR-33) |
| attendanceGrantedNow | Boolean | 이 요청에서 오늘 출석분을 방금 지급했으면 true (SCR-39 출석 토스트, 하루 한 번만 true. 2026-11-23). 2026-11-29부터 53 응답에서만 true |
| businessBalance | Integer | 운영 지급분 남은 양 (2026-11-29 추가). 대부분 0 |

| 이름 | 타입 | 설명 |
| --- | --- | --- |
| todayUsed | Integer | 오늘(0시부터) 쓴 크레딧 |
| invitedFriends | Integer | 초대 보상을 받은 횟수 ('2,000 · 친구 2명 초대') |

```json
{ "todayRemaining": 3450, "attendanceRemaining": 1450, "attendanceExpiresAt": "2026-12-01T20:00:00Z", "inviteBalance": 2000, "low": false, "exhausted": false, "todayUsed": 50, "invitedFriends": 2 }
```

> ✅ **200 OK**

## 34. GET /api/credits/transactions — 크레딧 내역
- 분류: 크레딧
- 설명: 크레딧 화면 내역 표. 최신순
- 와이어프레임: SCR-30 크레딧

> 2026-11-23 (12/1 베타 7단계): 크레딧 내역 추가

- 테이블: `credit_ledger` · 인증: 필요

#### [GET] /api/credits/transactions?filter=&cursor=&size=

#### 🛫 Query

| 이름 | 타입 | 필수 | 설명 |
| --- | --- | --- | --- |
| filter | String | X | `ALL`(기본) · `ATTENDANCE`(출석 지급 · 소멸) · `USE` · `INVITE` |
| cursor | String | X | 앞 응답의 `nextCursor` |
| size | Integer | X | 기본 20, 최대 50 |

#### 🛬 Response

| 이름 | 타입 | 설명 |
| --- | --- | --- |
| items | Array | `id` · `type`(`ATTENDANCE` · `INVITE` · `BUSINESS` · `REFUND` · `USE` · `EXPIRE`) · `title` · `change`(지급 +, 사용 · 소멸 −) · `balanceAfter`(이 변동 뒤 전체 잔액) · `createdAt`. `BUSINESS`(운영 지급, 2026-11-29) · `REFUND`(음성이 끝까지 못 나간 턴의 보이스 환불, 2026-12-01, 28 '음성')는 `filter=ALL`에만 나온다 |
| nextCursor | String | 더 이전 내역. 없으면 null |

- `title`: 출석 "출석" · 소멸 "출석분 소멸" · 초대 "친구 초대 · <상대 닉네임>님 …" · 운영 지급 "캡슐 지급" · 사용은 차감하는 쪽이 정함 (예: "보이스 대화 · 채린"). 문구는 확정 필요
  - 초대한 사람 몫: "친구 초대 · 민지님 첫 연결" (민지 = 코드를 입력하고 첫 연결을 마친 친구, 피그마 SCR-30)
  - 받은 사람 몫: "친구 초대 · 성욱님 초대" (성욱 = 코드를 준 사람. 피그마에 없어 확정 필요)
  - 닉네임은 지급할 때의 값으로 남는다 (나중에 닉네임을 바꾸거나 탈퇴해도 내역 문구는 그대로)

> 2026-11-23: 초대 내역 문구에 상대 닉네임을 넣음 ("친구 초대" → "친구 초대 · 민지님 첫 연결" · "친구 초대 · 성욱님 초대")

```json
{
  "items": [
    { "id": 931, "type": "USE", "title": "보이스 대화 · 채린", "change": -20, "balanceAfter": 3450, "createdAt": "2026-12-01T03:00:00Z" },
    { "id": 930, "type": "ATTENDANCE", "title": "출석", "change": 1500, "balanceAfter": 3470, "createdAt": "2026-11-30T20:00:05Z" },
    { "id": 929, "type": "EXPIRE", "title": "출석분 소멸", "change": -320, "balanceAfter": 1970, "createdAt": "2026-11-30T20:00:05Z" }
  ],
  "nextCursor": null
}
```

> ✅ **200 OK**

> ❌ **400** INVALID_REQUEST (filter · size · cursor)

## 35. GET /api/referrals/me — 초대 현황
- 분류: 크레딧
- 설명: 친구 초대 화면. 내 코드 · 링크 · 보상 받은 수 · 초대한 친구 목록 · 내가 코드를 입력할 수 있는지
- 와이어프레임: SCR-31 친구 초대

> 2026-11-23 (12/1 베타 8단계): 친구 초대 추가

- 테이블: `referrals`, `users` · 인증: 필요

#### [GET] /api/referrals/me

#### 🛬 Response

| 이름 | 타입 | 설명 |
| --- | --- | --- |
| code | String | 내 초대 코드 (`users.referral_code`) |
| link | String | 초대 링크 (`https://capsule.ai.kr/i/<code>`, 주소는 서버 설정 `capsule.referral.link-base`) |
| rewardedCount · maxRewards | Integer | 보상받은 초대 수 / 10 |
| rewardedCredits | Integer | 초대로 받은 크레딧 (초대한 사람 몫 합) |
| friends | Array | 내 코드를 입력한 친구, 최근 순. `nickname` · `status`(`JOINED` 코드 입력함 · `QUALIFIED` 첫 연결 완료) · `rewarded`(내가 보상을 받았는지) · `joinedAt`(친구 가입 시각). 탈퇴한 친구는 `nickname` null |
| canEnterCode | Boolean | 받은 코드를 아직 입력할 수 있는지 (입력 안 함 + 가입 7일 안) |
| codeInputDeadline | String | 입력 마감 시각 (가입 + 7일). 입력했거나 지났으면 null |

```json
{
  "code": "CAP-7K2Q", "link": "https://capsule.ai.kr/i/CAP-7K2Q",
  "rewardedCount": 2, "maxRewards": 10, "rewardedCredits": 2000,
  "friends": [
    { "nickname": "준호", "status": "JOINED", "rewarded": false, "joinedAt": "2026-12-02T10:00:00Z" },
    { "nickname": "민지", "status": "QUALIFIED", "rewarded": true, "joinedAt": "2026-12-01T09:00:00Z" }
  ],
  "canEnterCode": true, "codeInputDeadline": "2026-12-08T09:00:00Z"
}
```

> ✅ **200 OK**

## 36. POST /api/referrals — 초대 코드 입력
- 분류: 크레딧
- 설명: 받은 초대 코드 입력. 가입 마지막 단계(링크로 오면 자동 입력)와 친구 초대 화면
- 와이어프레임: SCR-64 · SCR-31

> 2026-11-23 (12/1 베타 8단계): 초대 코드 입력 추가

#### 초대 규칙 (PRD · 노션 '기능 추가')

- 코드 입력은 가입 후 7일 안에 한 번. 자기 코드 · 같은 기기(입력한 `deviceHash` 또는 내 가입 기기가 초대한 사람의 가입 기기와 같음)는 거절
- 보상은 입력할 때 주지 않고, 입력한 뒤 **처음 끝나는 연결**(22)에서 준다: 받은 사람 1,000 · 초대한 사람 1,000 (초대분, 사라지지 않음)
- 초대한 사람 보상은 10명까지. 11번째부터 초대한 사람 몫은 없고 받은 사람 몫은 준다 (확정 필요: 받은 사람에게도 안 줄지)
- 코드는 대소문자를 가리지 않음. 탈퇴한 사람의 코드는 없는 코드

- 테이블: `referrals`, `users`, `signup_devices` · 인증: 필요

#### [POST] /api/referrals

#### 🛫 Request

| 이름 | 타입 | 필수 | 설명 |
| --- | --- | --- | --- |
| code | String | O | 받은 초대 코드 |
| deviceHash | String | O | 기기 값 (64자 이하) |

```json
{ "code": "CAP-7K2Q", "deviceHash": "d1f0..." }
```

#### 🛬 Response

```json
{ "inviterNickname": "성욱", "rewardOnFirstConnection": 1000 }
```

> ✅ **201 Created**

> ❌ **400** INVALID_REQUEST (빈 값 · 길이) · REFERRAL_SELF · REFERRAL_EXPIRED (가입 7일 지남) · REFERRAL_SAME_DEVICE · **404** REFERRAL_CODE_NOT_FOUND · **409** REFERRAL_ALREADY_ENTERED

## 37. GET /api/mates/me — 내 메이트
- 분류: 연결
- 설명: 한 번이라도 연결한 메이트와 메이트별 친밀도 · 표정 컬렉션 · 최근 기록
- 와이어프레임: SCR-23 내 메이트

> 2026-11-23 (12/1 베타): 추가 (노션 API 명세서 B3, 피그마 M-1~M-3)

- 테이블: `connections`, `user_character_relations`, `user_unlocked_contents`, `characters`, `character_contents` · 인증: 필요

#### [GET] /api/mates/me

#### 🛬 Response

| 이름 | 타입 | 설명 |
| --- | --- | --- |
| mates | Array | 마지막 연결이 최근인 순. 끝난 연결이 하나도 없으면 `[]` |

`mates[]`

| 이름 | 타입 | 설명 |
| --- | --- | --- |
| id · name · cardImageUrl | | 메이트 (11 `mates[]`와 같음) |
| firstMetAt · lastConnectedAt | String | 처음 · 마지막 연결 시작 시각 |
| connectionCount | Integer | 끝난 연결 수. 연결 시간 60초 미만인 연결은 빼고 센다 (아래 '짧은 연결') |
| totalPresentSeconds · totalConnectedSeconds | Integer | 누적 함께한 시간 · 연결 시간 (짧은 연결 제외, 2026-12-01) |
| relation | Object | `stage` · `stageName` · `nextStageName`(5단계면 null) · `nextStageSeconds`(다음 단계까지 남은 인정 시간, 5단계면 null) · `stageProgress`(0~100, 2026-11-24 (화면 대조)) |
| unlocks | Array | 이 메이트의 해금 콘텐츠 전부, 열리는 단계 순. `id` · `type`(EXPRESSION · VOICE_LINE) · `title` · `unlockStage` · `unlockStageName` · `expressionName` · `assetUrl` · `unlocked` |
| recent | Array | 최근 끝난 연결 5개(짧은 연결은 빼고 고름) `connectionId` · `startedAt`(2026-11-28) · `endedAt` · `presentSeconds` · `connectedSeconds` (누르면 23). 취소한 연결(22 `CANCELLED`)은 이 화면의 모든 값에서 빠짐. 전체 목록은 54 (`mateId`) |

#### 짧은 연결 (37 · 38 · 54 공통)

- 연결 시간(`connectedSeconds`)이 60초 미만인 끝난 연결(바로 끊은 0초 연결 포함)은 **37 · 38 · 54의 모든 값에서 뺀다**: 횟수(37 `connectionCount`, 38 `connectionCount` · `connectedDays` · `buckets[].connectionCount` · `mates[].connectionCount`), 시간 합계(37 `total*`, 38 `total*` · `buckets[].*Seconds` · `mates[].*Seconds`), 목록(37 · 38 `recent`, 54). 그래서 합계는 54 목록의 합과 같다
- 프론트는 60초 미만 연결을 목록에 보이지 않고 캡슐도 주지 않는다. 합계 · 횟수 · 목록이 같은 기준이 되게 하려는 것
- 37의 메이트 목록(`mates[]`)은 그대로: 짧은 연결만 있는 메이트도 나오고 `connectionCount` · 시간 합계가 0일 수 있다. `firstMetAt` · `lastConnectedAt`은 짧은 연결도 본다
- 친밀도 인정(22)과 홈의 오늘 시간(11)은 이 규칙과 상관없다 (짧은 연결도 들어감)

> 2026-12-01: 프론트 요청(38 '확정 필요'였던 0초 연결). 60초 미만 연결은 횟수 · 함께한 날 · 목록에서 뺀다

> 2026-12-01 (프론트 요청 2): 시간 합계에서도 뺀다. 합계(38 날짜 칸 742초)와 54 목록 합(615초)이 짧은 연결만큼 달랐다

```json
{
  "mates": [
    {
      "id": 1, "name": "채린", "cardImageUrl": "https://cdn.../chaerin/card.png",
      "firstMetAt": "2026-12-01T09:00:00Z", "lastConnectedAt": "2026-12-03T12:00:02Z", "connectionCount": 4,
      "totalPresentSeconds": 25200, "totalConnectedSeconds": 30000,
      "relation": { "stage": 3, "stageName": "친구", "nextStageName": "친한 친구", "nextStageSeconds": 10800 },
      "unlocks": [ { "id": 9, "type": "EXPRESSION", "title": "수줍은 웃음", "unlockStage": 3, "unlockStageName": "친구", "expressionName": "shy", "assetUrl": null, "unlocked": true } ],
      "recent": [ { "connectionId": 812, "startedAt": "2026-12-03T12:00:02Z", "endedAt": "2026-12-03T12:32:10Z", "presentSeconds": 1500, "connectedSeconds": 1920 } ]
    }
  ]
}
```

> ✅ **200 OK**

## 38. GET /api/records — 내 기록
- 분류: 연결
- 설명: 기간별 함께한 시간 · 연결 시간, 달력, 메이트별 요약, 최근 연결
- 와이어프레임: SCR-24 주간 · SCR-25 월간 · SCR-26 메이트별

> 2026-11-23 (12/1 베타): 추가 (노션 API 명세서 B4, 피그마 H-1~H-7). 카메라를 끈 사용자도 기록이 보이게 연결 시간을 함께 준다

- 테이블: `connections`, `characters` · 인증: 필요

#### [GET] /api/records?range=WEEK&date=2026-12-03&mateId=

#### 🛫 Query

| 이름 | 타입 | 필수 | 설명 |
| --- | --- | --- | --- |
| range | String | O | `DAY`(그날 하루) · `WEEK`(월~일) · `MONTH` · `YEAR` |
| date | String | X | 기준 날짜 `YYYY-MM-DD` (한국, 0시 기준 하루). 기본 오늘 |
| mateId | Long | X | 주면 그 메이트 연결만 (SCR-26 메이트 선택) |

#### 🛬 Response

| 이름 | 타입 | 설명 |
| --- | --- | --- |
| from · to | String | 기간 첫날 · 마지막 날 |
| totalPresentSeconds · totalConnectedSeconds | Integer | 기간 합 |
| connectedDays · connectionCount | Integer | 연결한 날 수 · 연결 수 (짧은 연결 제외, 37 '짧은 연결'. 짧은 연결만 있는 날은 세지 않음) |
| buckets | Array | DAY · WEEK · MONTH는 날짜별, YEAR는 월별(`YYYY-MM`) `key` · `presentSeconds` · `connectedSeconds` · `connectionCount`(그 칸의 연결 수, 짧은 연결 제외). 연결이 없는 칸도 0으로 |
| mates | Array | 기간 안 메이트별 `mateId` · `name` · `presentSeconds` · `connectedSeconds` · `connectionCount`(짧은 연결 제외) · `stage`(지금 친밀도) |
| recent | Array | 기간 안 최근 끝난 연결 5개(DAY는 그날 연결 전부). 짧은 연결은 빼고 고른다. 전체 목록은 54 `connectionId` · `mateId` · `mateName` · `startedAt`(2026-11-28) · `endedAt` · `presentSeconds` · `connectedSeconds`. 취소한 연결(22 `CANCELLED`)과 짧은 연결(60초 미만)은 이 화면의 모든 값에서 빠짐 |

- 연결은 시작한 날(0시 기준)에 센다. 끝난 연결만 (진행 중은 빠짐)
- 60초 미만 연결: 모든 값에서 빠짐(메이트 목록 `mates`에도 안 나옴, 37 '짧은 연결', 2026-12-01)

> 2026-12-01: 프론트 요청. `buckets[].connectionCount` 추가(날짜 칸의 「연결 N회」, 합계와 같은 기준), `range=DAY` 추가(날짜를 누르면 그날 연결 전부를 `recent`로). 0초로 끝난 연결(취소 아님)도 이 화면의 모든 값에서 뺀다 (승희 확정)

> 2026-12-01 (같은 날 보충): 60초 미만 연결은 횟수 · 함께한 날 · `recent`에서 뺀다 (37 '짧은 연결'). 시간 합계에는 그대로. 연결 목록 전체는 54 (`range=DAY`의 `recent`는 54로 옮겨 갈 때까지 남긴다)

```json
{
  "from": "2026-11-30", "to": "2026-12-06", "totalPresentSeconds": 18000, "totalConnectedSeconds": 21600,
  "connectedDays": 4, "connectionCount": 6,
  "buckets": [ { "key": "2026-11-30", "presentSeconds": 3600, "connectedSeconds": 4200, "connectionCount": 2 } ],
  "mates": [ { "mateId": 1, "name": "채린", "presentSeconds": 18000, "connectedSeconds": 21600, "connectionCount": 6, "stage": 3 } ],
  "recent": [ { "connectionId": 812, "mateId": 1, "mateName": "채린", "startedAt": "2026-12-03T12:00:02Z", "endedAt": "2026-12-03T12:32:10Z", "presentSeconds": 1500, "connectedSeconds": 1920 } ]
}
```

> ✅ **200 OK**

> ❌ **400** INVALID_REQUEST (`range` 없음 · 형식)

## 39. GET /api/referrals/{code} — 초대 코드 확인
- 분류: 크레딧
- 설명: 초대 코드를 적용하기 전에 누구 코드인지 확인. 초대 링크 랜딩(로그인 전)과 가입 마지막 단계의 '확인'
- 와이어프레임: SCR-41 초대 랜딩 · SCR-64 ③

> 2026-11-23 (12/1 베타): 추가 (노션 API 명세서 E3)

- 테이블: `users` · 인증: **불필요**. 대소문자 무시, 탈퇴한 사람의 코드는 없는 코드. 자기 코드 · 이미 입력함 · 7일은 여기서 보지 않음 (36에서)

#### 🛬 Response

```json
{ "inviterNickname": "성욱", "rewardOnFirstConnection": 1000 }
```

> ✅ **200 OK**

> ❌ **404** REFERRAL_CODE_NOT_FOUND · **429** TOO_MANY_REQUESTS (같은 IP 1분에 30번)

## 40. PUT /api/messages/{requestId}/rating — 답변 평가
- 분류: 대화
- 설명: 메이트 답장에 👍 · 👎. 다시 누르면 덮어쓰고 null이면 취소
- 와이어프레임: SCR-54

> 2026-11-23 (12/1 베타): 추가 (노션 API 명세서 F1)

- 테이블: `chat_messages.rating` · 인증: 필요. `requestId`는 32의 `requestId`(내 대화방의 답장)

#### 🛫 Request

```json
{ "rating": "DOWN" }
```

> ✅ **204 No Content**

> ❌ **400** INVALID_REQUEST (`UP` · `DOWN` · null 말고) · **404** MESSAGE_NOT_FOUND (없거나 내 답장이 아님)

## 41. POST /api/messages/{requestId}/report — 답변 신고
- 분류: 대화
- 설명: 메이트 답장 신고. 신고한 답장은 대화방(32)과 다음 답장의 이전 대화에서 빠진다
- 와이어프레임: SCR-54

> 2026-11-23 (12/1 베타): 추가 (노션 API 명세서 F2)

- 테이블: `chat_reports`, `chat_messages.hidden_at` · 인증: 필요. 처리(`status` OPEN → RESOLVED · DISMISSED)는 베타 동안 운영자가 DB에서

#### 🛫 Request

| 이름 | 타입 | 필수 | 설명 |
| --- | --- | --- | --- |
| reason | String | O | `INAPPROPRIATE`(불쾌 · 선정적) · `VIOLENT`(폭력 · 위험) · `OUT_OF_CHARACTER`(캐릭터와 안 맞음) · `OTHER` |
| detail | String | X | 300자 이하. `OTHER`면 필수 |

```json
{ "reason": "OTHER", "detail": "갑자기 말투가 바뀌었어요" }
```

#### 🛬 Response

```json
{ "reportId": 41 }
```

> ✅ **201 Created**

> ❌ **400** INVALID_REQUEST · **404** MESSAGE_NOT_FOUND · **409** ALREADY_REPORTED

## 42. POST /api/feedback — 베타 피드백
- 분류: 연결 기록
- 설명: 연결 기록 위 한 번 누르기 평가(하루 1번)와 설정의 '의견 보내기'
- 와이어프레임: SCR-55

> 2026-11-23 (12/1 베타): 추가 (노션 API 명세서 F3). 스크린샷 첨부는 파일 저장소가 정해지면 (확정 필요)

- 테이블: `beta_feedback` · 인증: 필요

#### 🛫 Request

| 이름 | 타입 | 필수 | 설명 |
| --- | --- | --- | --- |
| kind | String | O | `RATING` · `BUG` · `SUGGESTION` |
| score | Integer | RATING이면 O | 1~4 |
| text | String | BUG · SUGGESTION이면 O | 1,000자 이하 (RATING은 한 줄 의견, 선택) |
| connectionId | Long | X | 연결 기록에서 보낼 때 (내 연결이어야 함) |

```json
{ "kind": "RATING", "score": 4, "text": "채린이 반응이 귀여워요", "connectionId": 812 }
```

#### 🛬 Response

```json
{ "feedbackId": 77 }
```

> ✅ **201 Created**

> ❌ **400** INVALID_REQUEST · **409** FEEDBACK_ALREADY_TODAY (오늘 RATING을 이미 함, 0시 기준)

## 43. GET /api/notifications — 알림 목록
- 분류: 홈
- 설명: GNB 벨의 알림 모아 보기. 최신순
- 와이어프레임: SCR-63
- 백엔드: 2026-11-24 (화면 대조)

> 2026-11-24 (화면 대조): 추가 (ADR 0035)

- 테이블: `notifications` · 인증: 필요

#### 🛫 Request (Query)

| 이름 | 타입 | 필수 | 설명 |
| --- | --- | --- | --- |
| before | Long | X | 이 id보다 오래된 것부터 (다음 페이지). 없으면 최신부터 |
| size | Integer | X | 1~50, 기본 20 |

#### 🛬 Response

| 이름 | 타입 | 설명 |
| --- | --- | --- |
| items | Array | `id` · `type` · `title` · `body`(없으면 null) · `link`(누르면 갈 곳, 없으면 null) · `read` · `createdAt` |
| unreadCount | Integer | 안 읽은 알림 수 (8 `unreadNotifications`와 같음) |
| nextBefore | Long | 다음 페이지를 부를 `before`. 끝이면 null |

알림 종류 `type`

| type | 언제 | title 예 | link |
| --- | --- | --- | --- |
| `STAGE_UP` | 연결을 끝내 친밀도 단계가 올랐을 때 (22) | 채린과 "친구"가 됐어요 · 새 표정 | `/mates/me` |
| `ATTENDANCE` | 그날 출석 크레딧을 받았을 때 (53) | 오늘 출석 크레딧 1,500 | `/credits` |
| `REFERRAL_REWARD` | 초대 보상을 받았을 때 (받은 사람 · 초대한 사람) | 민지님 첫 연결 · 크레딧 1,000 | `/credits/invite` |

```json
{ "items": [ { "id": 31, "type": "STAGE_UP", "title": "채린과 \"친구\"가 됐어요 · 새 표정", "body": null, "link": "/mates/me", "read": false, "createdAt": "2026-11-24T03:00:00Z" } ], "unreadCount": 1, "nextBefore": null }
```

> ✅ **200 OK**

- 운영 공지(예: "남학생 메이트가 곧 공개돼요")는 아직 없음 (보낼 곳 · 화면 확정 필요)
- 90일 지난 알림은 목록에서 빠짐

## 44. POST /api/notifications/read — 알림 읽음
- 분류: 홈
- 설명: 알림 모아 보기를 열면 읽음 처리
- 와이어프레임: SCR-63
- 백엔드: 2026-11-24 (화면 대조)

- 테이블: `notifications` · 인증: 필요

#### 🛫 Request

| 이름 | 타입 | 필수 | 설명 |
| --- | --- | --- | --- |
| ids | Array(Long) | X | 읽음 처리할 알림. 없으면 내 알림 전부 |

#### 🛬 Response

`{ "unreadCount": 0 }`

> ✅ **200 OK** · 내 알림이 아닌 id는 무시

## 45. POST /api/beta/waitlist — 출시 알림 신청
- 분류: 온보딩
- 설명: 베타 정원이 찼을 때 이메일을 남겨 출시 알림을 받음
- 와이어프레임: SCR-46 '출시 알림 받기'
- 백엔드: 2026-11-24 (화면 대조)

- 테이블: `beta_waitlist` · 인증: **불필요**

#### 🛫 Request

`{ "email": "name@example.com" }`

#### 🛬 Response

> ✅ **204 No Content** · 이미 신청한 이메일이어도 204 (중복 신청은 한 줄)

> ❌ **400** INVALID_EMAIL · **429** TOO_MANY_REQUESTS (같은 IP 1분에 5번)

- 실제 메일 발송(출시 때)은 운영이 이 목록으로 (확정 필요)

## 46. POST /api/mates/{mateId}/alert — 메이트 공개 알림 신청
- 분류: 온보딩 · 홈
- 설명: 준비 중 메이트의 '알림 받기'
- 와이어프레임: SCR-53 '12월 중 공개 · 알림 받기'
- 백엔드: 2026-11-24 (화면 대조)

- 테이블: `mate_alerts` · 인증: 필요

#### 🛬 Response

> ✅ **204 No Content** · 이미 신청했어도 204

> ❌ **404** MATE_NOT_FOUND · **409** MATE_ALREADY_OPEN (준비 중이 아닌 메이트)

- 공개됐을 때 알림(43 `MATE_OPEN`)은 공개 절차가 정해지면 (확정 필요)

## 47. POST /api/mates/{mateId}/conversation/reset — 대화 초기화
- 분류: 대화
- 설명: 이 메이트와의 대화를 처음부터. 대화방 기록 · 지난 대화 요약 · 메이트가 기억한 사실을 지움
- 와이어프레임: SCR-36 '초기화' (경고 → 대화 정지 → 초기화 단계)
- 백엔드: 2026-11-24 (화면 대조)

> 2026-11-24 (화면 대조): 추가. 확정 필요: SCR-36의 '초기화'가 사용자가 누르는 버튼인지, 안전 위반 제재 단계(서버가 하는 것)인지. 지금은 사용자가 누르는 API로 만들고, 제재로 정해지면 같은 동작을 안전 규칙에서 부름

> 2026-12-02 (프론트 요청): 연결 중에도 허용 (옛: 409 CONNECTION_IN_PROGRESS). 통화 화면 채팅창에서 초기화

- 테이블: `chat_messages`(`hidden_at`), `conversation_recaps`, `character_memories`, `dialogue_states` · 인증: 필요

#### 🛬 Response

> ✅ **204 No Content**

> ❌ **404** MATE_NOT_FOUND

- 메시지는 지우지 않고 가린다(`hidden_at`, 신고 41과 같음): 대화방(32) · 다음 답장의 이전 대화에서 빠짐. 친밀도 · 호감도 · 해금 · 크레딧은 그대로
- 안전 정지(403 CHAT_SUSPENDED)는 풀리지 않음
- 이 메이트와 연결 중이면: 이 연결의 다음 답장(20 · 28) · 말 걸기(19)는 이전 대화 없이 만든다(연결의 대화 상태도 비움). 연결 시작 때 고정한 장면(에피소드 · 배경 · 의상)은 그대로. 호감도 되풀이 상한(같은 태도 · 고민 털어놓음 연결당 한 번)은 초기화로 풀리지 않는다
- 답장을 만드는 중에 초기화하면 그 답장 한 줄은 남을 수 있다 (프론트는 답장을 받는 동안 버튼을 막음)
- 22 · 23 `messageCount`는 줄지 않는다 (가린 턴도 셈)

## 50. GET /api/mates/{mateId}/episodes — 에피소드 목록
- 분류: 연결
- 설명: 이 메이트의 장면(에피소드 = 세계관) 목록 · 열렸는지 · 다음 연결에서 쓸 장면. 장면은 친밀도 단계로 열리고, 열린 장면은 언제든 고를 수 있다(51)
- 백엔드: 2026-11-28 (ADR 0039)

> 2026-12-03: 열린 장면이면 언제든 고를 수 있다 (PM 기획 추가분 '세계관 선택': 3단계까지 열었으면 EP01~03 중에서 고른다. 옛: 다 열린 뒤에만). `selectable`은 에피소드가 있는 메이트면 true. 통화 중에 새 장면이 열려도 통화 중에는 알리지 않고 끝난 뒤 기록 화면에서 알린다(프론트, `unlockedAt`으로)
>
> 2026-11-28: 추가. 결정(E-1): 해금은 친밀도 단계, 다 열린 뒤에는 자유롭게 이동. 확정 필요(E-3 · E-5): 고르는 화면 · 새 장면이 열렸을 때 알리는 방법은 프론트 · 기획

- 테이블: `character_profiles.episodes` · `mate_episode_choices` · 인증: 필요

#### 🛬 Response

| 이름 | 타입 | 설명 |
| --- | --- | --- |
| current | String | 다음 연결에서 쓸 장면 코드. 고른 게 있고 그 장면이 열려 있으면 그것, 아니면 열린 것 중 마지막(가장 최근에 열린 장면). 에피소드가 없는 메이트면 null. 지금 연결 중인 장면과 다를 수 있다(장면은 연결마다 처음 정한 값으로 끝까지 간다, 2026-11-29) |
| selectable | Boolean | 고를 수 있는지. 에피소드가 있는 메이트면 true (2026-12-03. 옛: 다 열렸을 때만). 장면마다 고를 수 있는지는 `episodes[].unlocked` |
| stage | Integer | 지금 친밀도 단계 1~5 (37과 같은 값) |
| episodes | Array | 파일 순서. 없으면 `[]` |
| episodes[].code · title | String | 장면 코드(`EP01`) · 이름 |
| episodes[].unlockStage | Integer | 이 친밀도 단계부터 열림 |
| episodes[].unlocked | Boolean | 지금 열렸는지 |
| episodes[].background | Object | 이 장면의 배경 `code` · `name` · `imageUrl`. 장면에 배경이 없거나 그 배경이 아직 등록되지 않았으면 null (2026-11-29) |
| episodes[].outfit | Object | 이 장면의 의상 `code` · `name` · `imageUrl`(의상 그림). 없거나 아직 등록되지 않았으면 null (2026-11-29) |
| episodes[].place | String | 화면에 보이는 장소 이름 (`교실`). 없으면 null (2026-11-29) |
| episodes[].summary | String | 한 줄 소개. 없으면 null (2026-11-29) |
| episodes[].sampleLine | String | 대사 예시 한 줄 (따옴표 없이). 없으면 null (2026-11-29) |
| episodes[].unlockedAt | String | 이 장면이 열린 때 (ISO-8601) = `unlockStage` 단계에 처음 닿은 때. 1단계 장면은 처음 만난 때. 잠겼거나 시각을 모르면(정산 기록 전에 오른 단계) null (2026-11-29) |

> 2026-11-29: 에피소드마다 `background` · `outfit` 추가 (ADR 0041). 장면 고르기 · 해금 화면에서 미리 보여 줄 수 있다. 실제로 바뀌는 건 다음 연결(16)부터
>
> 2026-11-29: `place` · `summary` · `sampleLine` · `unlockedAt` 추가 (프론트 요청 '세계관'). 세계관 = 이 에피소드라 37 `unlocks[]`에 `WORLD`를 따로 두지 않고 여기서 읽는다. 문구는 캐릭터 설정 `characters/<code>/screen.yml`에 있고 프롬프트에는 안 들어간다(2026-12-05: 파일 분리 ADR 0059로 경로만 바뀜). 의상 이름은 `outfit.name`

```json
{ "current": "EP03", "selectable": true, "stage": 3,
  "episodes": [ { "code": "EP01", "title": "노을 진 방과 후 교실", "unlockStage": 1, "unlocked": true,
                  "background": { "code": "classroom_sunset", "name": "노을 진 교실", "imageUrl": "https://…/chaerin/bg/v1/ep01.webp" },
                  "outfit": { "code": "school_uniform", "name": "기본 교복", "imageUrl": "https://…/chaerin/outfit/v1/ep01.webp" },
                  "place": "교실", "summary": "수업이 모두 끝난 교실에서 짝꿍 채린과 처음 함께 보내는 기본 세계관",
                  "sampleLine": "창밖 좀 봐. …노을 지네. 뭐, 그렇다고.", "unlockedAt": "2026-11-20T10:00:00Z" },
                { "code": "EP04", "title": "불 켜진 학교 도서관", "unlockStage": 4, "unlocked": false, "background": null, "outfit": null,
                  "place": "학교 도서관", "summary": "…", "sampleLine": "…", "unlockedAt": null } ] }
```

> ✅ **200 OK** · ❌ **404** MATE_NOT_FOUND

## 51. PUT /api/mates/{mateId}/episode — 에피소드 고르기
- 분류: 연결
- 설명: 열린 장면 중 다음에 쓸 장면을 고른다. **다음 연결부터** 그 장면 (지금 연결은 처음 정한 장면 그대로. 통화 중에 단계가 올라도 그 통화의 장면은 바뀌지 않는다)
- 백엔드: 2026-11-28 (ADR 0039)

> 2026-12-03: 열린(`unlockStage` ≤ 지금 단계) 장면이면 언제든 고른다 (PM 기획 추가분. 옛: 다 열린 뒤에만). 잠긴 장면을 고르면 409 EPISODE_LOCKED 그대로
>
> 2026-11-28: 추가 (E-1 '다 해금된 이후에는 자유롭게 이동')
>
> 2026-11-29: 장면은 연결 단위로 고정. 연결을 시작할 때(16, ADR 0041. 옛: 처음 말할 때) 정하고 끝날 때까지 그대로라, 친밀도가 오르거나 여기서 새로 골라도 다음 접속부터 바뀐다 (`mate_connection_episodes`)

- 테이블: `mate_episode_choices` · `mate_connection_episodes` · 인증: 필요

#### 🛫 Request

| 이름 | 타입 | 필수 | 설명 |
| --- | --- | --- | --- |
| code | String | ✅ | 장면 코드 (50의 `episodes[].code`) |

#### 🛬 Response

50과 같은 모양 (`current`가 고른 장면)

> ✅ **200 OK** · ❌ **404** MATE_NOT_FOUND · EPISODE_NOT_FOUND (없는 코드) · **409** EPISODE_LOCKED (아직 잠긴 장면)

## 48. GET /api/login-mates — 로그인 화면 메이트
- 분류: 온보딩
- 설명: 로그인 전 화면(SCR-01 '채린 깨우기')에서 움직일 메이트와 모델. 로그인 없이
- 와이어프레임: SCR-01
- 백엔드: 2026-11-25

> 2026-11-25: 추가 (프론트 요청: 로그인 화면용 메이트 모델 공개 API)

- 테이블: `characters` · `live2d_models` · 인증: **불필요**

#### 🛬 Response

| 이름 | 타입 | 설명 |
| --- | --- | --- |
| mates | Array | 로그인 화면에 띄울 메이트, 정렬 순서. 공개된(준비 중 아님) · 활성 · 전연령(`ALL`) · 모델이 있는 메이트만. 없으면 `[]` |
| mates[].id · name · ageRating | | 메이트 (31과 같음) |
| mates[].cardImageUrl | String | 모델을 불러오기 전 · 실패했을 때 보여 줄 정지 이미지 (11 홈 카드와 같은 그림). 없으면 null |
| mates[].model | Object | 31 메이트 상세의 `model`과 **문자 하나까지 같은 값** (주소에 쿼리 · 서명 없음). 로그인 뒤 다시 불러오지 않고 재사용 |

```json
{ "mates": [ { "id": 1, "name": "채린", "ageRating": "ALL", "cardImageUrl": "https://cdn.../chaerin/card.webp",
  "model": { "format": "ALIVING2D_V2", "modelJsonUrl": "https://cdn.../chaerin/v2/model/model.json", "scale": 1.0, "offsetX": 0, "offsetY": 0,
             "engineUrl": "https://cdn.../aliving2d/v4/engine.js", "playerUrl": "https://cdn.../aliving2d/v4/player.js", "reactionsUrl": "https://cdn.../aliving2d/v4/reactions.json" } } ] }
```

> ✅ **200 OK** · `Cache-Control: public, max-age=300`

> ❌ **429** TOO_MANY_REQUESTS (같은 IP 1분에 60번)

- 모델 · 엔진 파일은 Supabase Storage 공개 버킷(ADR 0024)에 버전이 들어간 고정 경로로 둔다(`<이름>/v<번호>/`, `aliving2d/v<번호>/`). 파일의 긴 캐시(`max-age=31536000, immutable`)는 올릴 때 붙인다. 버킷은 CORS `*`
- 엔진 스크립트 출처는 Supabase Storage(`CAPSULE_CDN_BASE_URL`)라 웹 · API 서버와 다른 출처 → 프론트 허용 목록에 이 출처를 더해야 함

## 52. GET /api/attendance — 출석 상태
- 분류: 크레딧
- 설명: 홈 출석 칸(1~14일차)과 「출석하고 크레딧 받기」 버튼 상태
- 와이어프레임: 홈 출석 칸

> 2026-11-29: 추가 (프론트 요청 11/29 '버튼으로 받는 출석'). 출석은 53 버튼으로만 받는다 (33 '크레딧 규칙')

#### 출석 규칙 (확정)

- 칸은 베타 기간(12/1~14)에 맞춰 14칸 한 줄. 하루 1,500, 7일차 · 14일차도 같은 금액 (보상 연출은 화면에서만)
- 누적: 하루를 빠져도 처음부터 다시 하지 않고, 출석한 날 수만큼 칸이 찬다
- 하루 = 0시 KST (기록 · 친밀도와 같은 기준). 0시가 지나면 오늘 출석을 받을 수 있다 (어제 출석분은 오전 5시까지 남음)
- 14칸을 다 채우면 칸은 14에서 멈추고 더 지급하지 않는다

- 테이블: `credit_grants` (`kind = ATTENDANCE` 행 수 = 출석한 날 수) · 인증: 필요

#### 🛬 Response

| 이름 | 타입 | 설명 |
| --- | --- | --- |
| checkedToday | Boolean | 오늘(0시 기준) 받았는지 |
| cycleDay | Integer | 지금까지 채운 칸 수 (0~14). 0이면 아직 첫 출석 전 |
| totalDays | Integer | 누적 출석일. 지금은 `cycleDay`와 같음 (나중에 주기를 다시 돌릴 때를 위해 따로 둠) |
| cycleLength | Integer | 칸 수 14 (서버 값) |
| rewardPerDay | Integer | 하루 지급량 1500 |

```json
{ "checkedToday": false, "cycleDay": 3, "totalDays": 3, "cycleLength": 14, "rewardPerDay": 1500 }
```

> ✅ **200 OK**

## 53. POST /api/attendance/check-in — 오늘 출석하기
- 분류: 크레딧
- 설명: 「출석하고 크레딧 받기」 버튼. 오늘 출석분 1,500을 지급한다 (받은 다음 날 오전 5시에 남은 만큼 사라짐, 33)

> 2026-11-29: 추가 (52와 같이)

- 테이블: `credit_grants` · `credit_ledger` · `notifications` (43 `ATTENDANCE`) · 인증: 필요
- 연타나 두 탭에서 같은 날 두 번 와도 한 번만 지급한다 (사용자마다 한 줄로 처리 + `credit_grants (user_id, granted_on)` 유니크). 나중 요청은 409 ALREADY_CHECKED_IN

#### 🛫 Request

본문 없음

#### 🛬 Response

| 이름 | 타입 | 설명 |
| --- | --- | --- |
| granted | Integer | 이번에 지급한 양 (1500) |
| cycleDay | Integer | 지급 뒤 채운 칸 수 (52의 `cycleDay`) |
| credits | Object | 지급 뒤 크레딧 요약 (33 응답과 같은 모양, `attendanceGrantedNow: true`) |

```json
{ "granted": 1500, "cycleDay": 4, "credits": { "todayRemaining": 2500, "attendanceRemaining": 1500, "attendanceExpiresAt": "2026-12-04T20:00:00Z", "inviteBalance": 1000, "low": false, "exhausted": false, "attendanceGrantedNow": true, "todayUsed": 0, "invitedFriends": 1 } }
```

> ✅ **201 Created** · ❌ **409** ALREADY_CHECKED_IN (오늘 이미 받음) · ATTENDANCE_COMPLETED (14칸을 다 채움)

## 54. GET /api/connections — 끝난 연결 목록
- 분류: 연결
- 설명: 끝난 연결을 조건(메이트 · 날짜 · 기간)으로 최신순 목록. 페이지로 끝까지
- 와이어프레임: SCR-24 · 25 날짜를 누른 그날 연결 전체, SCR-23 내 메이트 「목록으로 보기」(그 메이트 연결 전체)

> 2026-12-01: 추가 (프론트 요청). 38 `recent`(최근 5개)와 37 `recent`(최근 5개) 밖의 연결을 하나하나 보여 주려고. 38 `range=DAY`의 '그날 연결 전부'도 이걸로 대신할 수 있다

- 테이블: `connections`, `characters` · 인증: 필요
- 기준은 38과 같다: 끝난 연결만(진행 중 · 취소 22 `CANCELLED` 빠짐), 시작한 날(0시 기준)에 센다, 연결 시간 60초 미만은 뺀다 (37 '짧은 연결')

#### [GET] /api/connections?mateId=1&date=2026-12-03&size=20&cursor=

#### 🛫 Query

모두 선택. 아무것도 주지 않으면 내 끝난 연결 전부(최신순)

| 이름 | 타입 | 필수 | 설명 |
| --- | --- | --- | --- |
| mateId | Long | X | 그 메이트 연결만 (내 메이트 「목록으로 보기」) |
| date | String | X | 그날(`YYYY-MM-DD`, 한국 0시 기준) 시작한 연결만 (내 기록 날짜 누르기). `from` · `to`와 같이 주면 400 |
| from · to | String | X | 기간(`YYYY-MM-DD`, 양끝 포함). 하나만 줘도 된다(그날부터 · 그날까지). `from`이 `to`보다 늦으면 400 |
| size | Integer | X | 한 번에 받을 개수. 기본 20, 1~50 (밖이면 400) |
| cursor | String | X | 다음 페이지: 앞 응답의 `nextCursor` 그대로. 다른 값이면 400 |

#### 🛬 Response

| 이름 | 타입 | 설명 |
| --- | --- | --- |
| connections | Array | 시작 시각이 최신인 순 (같으면 `connectionId` 큰 순) |
| nextCursor | String | 다음 페이지가 있으면 값, 없으면 `null` |

`connections[]`

| 이름 | 타입 | 설명 |
| --- | --- | --- |
| connectionId | Long | 누르면 23 연결 리포트 |
| mateId · mateName | Long · String | 메이트 |
| startedAt · endedAt | String | 시작 · 끝 시각 (UTC) |
| connectedSeconds · presentSeconds | Integer | 연결 시간 · 함께한 시간 (초) |

```json
{
  "connections": [
    { "connectionId": 812, "mateId": 1, "mateName": "채린", "startedAt": "2026-12-03T12:00:02Z", "endedAt": "2026-12-03T12:32:10Z", "connectedSeconds": 1920, "presentSeconds": 1500 }
  ],
  "nextCursor": "MjAyNi0xMi0wM1QxMjowMDowMlp8ODEy"
}
```

> ✅ **200 OK** · ❌ **400** INVALID_REQUEST (날짜 형식 · `date`와 `from`·`to`를 같이 줌 · `from` > `to` · `size` 범위 · 잘못된 `cursor`)

#### 프론트 참고

- 남의 메이트 id나 연결이 없는 조건이면 빈 목록(`[]`, `nextCursor: null`). 404가 아님
- `nextCursor`를 그대로 다음 요청에 붙이고 다른 조건(`mateId` · `date` · `from` · `to`)은 같게 보낸다. 조건을 바꾸면 처음(`cursor` 없이)부터

## 55. DELETE /api/mates/{mateId}/messages/{messageId} — 메시지 지우기
- 분류: 대화
- 설명: 채팅 패널에서 메시지 하나를 지운다
- 백엔드: 2026-12-01

> 2026-12-01: 추가 (승희 확정). 대화방 전체는 47

- 테이블: `chat_messages`(`hidden_at`) · 인증: 필요

#### 🛬 Response

> ✅ **204 No Content** (이미 지운 메시지도 204)

> ❌ **404** MESSAGE_NOT_FOUND (없는 id · 다른 메이트나 남의 대화방 메시지)

- 내 말 · 메이트 말(답장 · 먼저 한 말) 모두 지울 수 있다. 그 한 줄만 지운다 (사용자 말을 지워도 그 답장은 남음)
- 지우지 않고 가린다(`hidden_at`, 41 · 47과 같음): 대화방(32) · 다음 답장의 이전 대화 · 연결 끝 흐름 카드에서 빠진다
- 이미 정리된 기억(메이트가 기억한 사실)은 지우지 않는다. 기억까지 지우려면 47
- 연결 중에도 지울 수 있다. 다음 답장부터 빠짐

## 56. GET /api/me/consents — 약관 동의 내역
- 분류: 온보딩 · 홈
- 설명: 계정 설정 「약관」 탭. 약관마다 동의 여부 · 동의한 버전 · 동의일
- 와이어프레임: 계정 설정 약관 탭 (프론트 요청 2026-12-01)

> 2026-12-01: 추가 (프론트 요청)

- 테이블: `terms`, `term_versions`, `user_terms` · 인증: 필요
- 대상: 지금 시행 중인 약관 전부(1 `GET /api/terms`와 같은 약관 · 같은 순서)
- 동의 여부는 그 약관(어느 버전이든)의 `user_terms` 마지막 행으로 정한다. `user_terms`는 추가만 하는 기록이라 철회도 `agreed = false` 행으로 남는다 (schema.sql)

#### [GET] /api/me/consents

#### 🛬 Response

| 이름 | 타입 | 설명 |
| --- | --- | --- |
| consents | Array | 약관 표시 순서(1과 같음) |

`consents[]`

| 이름 | 타입 | 설명 |
| --- | --- | --- |
| code · name · required | String · String · Boolean | 1의 `code` · `name` · `required` |
| termVersionId | Long | 마지막으로 동의하거나 철회한 버전 id. 기록이 없으면 null |
| latestTermVersionId | Long | 지금 시행 중인 최신 버전 id (1의 `termVersionId`) |
| agreed | Boolean | 지금 동의한 상태인지 |
| agreedAt | String | 동의한 시각 (UTC ISO-8601, 공통 규칙). 지금 동의 상태가 아니면 null |
| withdrawnAt | String | 철회한 시각. 마지막 기록이 철회일 때만, 아니면 null |

```json
{ "consents": [
  { "code": "SERVICE", "name": "이용약관", "required": true, "termVersionId": 1, "latestTermVersionId": 1,
    "agreed": true, "agreedAt": "2026-11-28T01:12:00Z", "withdrawnAt": null },
  { "code": "MARKETING", "name": "마케팅 정보 수신 동의", "required": false, "termVersionId": 4, "latestTermVersionId": 4,
    "agreed": false, "agreedAt": null, "withdrawnAt": "2026-12-01T00:00:00Z" }
] }
```

> ✅ **200 OK** · ❌ **401** UNAUTHORIZED

#### 프론트 참고

- 시각은 공통 규칙대로 UTC(`Z`)다. 요청 예시의 `+09:00`가 아니라서 화면에서 한국 시간으로 바꿔 보여 준다
- `termVersionId` ≠ `latestTermVersionId`면 사용자가 동의한 뒤 약관이 새 버전으로 바뀐 것. 필수 약관의 재동의 화면은 이번 범위가 아니다(확정 필요)

## 57. PUT /api/me/consents/{code} — 선택 약관 동의 · 철회
- 분류: 온보딩 · 홈
- 설명: 선택 약관(지금은 `MARKETING`)을 켜고 끈다. 필수 약관은 철회할 수 없다

> 2026-12-01: 추가 (프론트 요청)

- 테이블: `user_terms` (추가만) · 인증: 필요

#### [PUT] /api/me/consents/{code}

#### 🛫 Request

| 이름 | 타입 | 필수 | 설명 |
| --- | --- | --- | --- |
| agreed | Boolean | O | true 동의 · false 철회 |
| termVersionId | Long | 동의할 때 O | 동의하는 버전 id. 그 약관의 지금 최신 버전(56 `latestTermVersionId`)이어야 함. 철회할 때는 보내지 않아도 됨 |

```json
{ "agreed": false }
{ "agreed": true, "termVersionId": 4 }
```

#### 🛬 Response

56 `consents[]` 한 건과 같은 모양 (바꾼 뒤 상태)

#### 서버가 하는 일

1. `code`가 지금 시행 중인 약관이 아니면 404 NOT_FOUND
2. 필수 약관을 철회하면(`agreed: false`) 400 TERMS_REQUIRED. 필수 약관도 최신 버전에 다시 동의하는 것(`agreed: true`)은 된다
3. 동의: `termVersionId`가 없거나 그 약관의 최신 버전이 아니면 400 INVALID_REQUEST
4. 지금 상태와 같으면(이미 같은 버전에 동의 · 이미 철회 · 동의한 적 없는데 철회) 기록을 더하지 않고 지금 상태를 돌려준다. 다르면 `user_terms`에 한 행 추가 (철회는 마지막으로 동의한 버전으로 `agreed = false`)

> ✅ **200 OK** · ❌ **400** TERMS_REQUIRED (필수 약관 철회) · INVALID_REQUEST (`agreed` 없음 · 동의인데 `termVersionId` 없음 · 최신 버전이 아님) · **401** UNAUTHORIZED · **404** NOT_FOUND (없는 약관 code)

#### 프론트 참고

- 마케팅 수신 동의를 보고 보내는 발송은 지금 없다. 서버가 보내는 메일은 인증번호(2) · 비밀번호 재설정(25)뿐이고 알림(43)은 서비스 안 알림이다. 마케팅 메일 · 알림을 만들 때 이 동의(`MARKETING`의 마지막 기록)를 보고 보내도록 한다
