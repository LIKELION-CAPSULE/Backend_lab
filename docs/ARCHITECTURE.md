# 캡슐 백엔드 구조

AI 메이트와 1:1로 '연결'해 노트북 앞의 시간을 함께 보내는 웹서비스(12/1 웹 베타, PRD `docs/product/prd-beta.md`)의 백엔드를 한 장으로 정리한다. 마지막 검증: develop `00e87f0` (#344까지).
설계 이유는 `docs/decisions/`(ADR), API·DB 명세는 `docs/specs/api.md`·`schema.sql`, 하네스는 `docs/HARNESS.md`에 있다.
메이트 대화(LLM · TTS)가 API 호출 하나에서 화면 · 소리까지 어떻게 흐르는지는 `docs/pipeline/README.md`(설명서)에 따로 있다.
여기 적힌 클래스·설정 이름은 코드에 실제로 있는 것만 썼다. 코드가 바뀌면 이 문서도 같이 고친다.
2026-11-23 스터디룸 → 메이트 전환 뒤 2026-11-29에 공부 시절 이름 · 죽은 코드를 걷어 냈다(예: `StudySession` → `MateConnection`). `SessionService` · `session_*` 같은 '세션' 이름은 아직 남아 있고 뜻은 '연결'이다. 이 문서는 클래스는 코드 이름, 개념은 베타 용어(메이트 · 연결 · 친밀도)로 쓴다.

---

## 1. 한눈에

Spring Boot 모듈러 모놀리스다. 앱은 하나지만 `com.capsule` 아래 여섯 개 업무 모듈(user, content, session, relation, dialogue, credit)과 공용 `common`으로 나뉜다.
모듈끼리는 상대 모듈의 `api` 패키지(인터페이스 + DTO)만 부른다. 경계는 Spring Modulith가 `ModularityTests`로 검사한다.
의존이 순환할 자리는 인터페이스를 거꾸로 둔다.
- session이 `SessionClosingHandler`(끊기) · `ConnectionOpeningHandler`(연결 시작 · 이어하기의 장면 · 배경 · 의상)를 두고 dialogue가 구현한다.
- user가 `ActiveSessionLookup` · `ConnectionOwnerLookup`을 두고 session이 구현한다.
- content가 `ConversationLookup`을 두고 dialogue가 구현한다.

이벤트는 둘이고 모두 동기, 같은 트랜잭션이다: 회원 탈퇴 `UserWithdrawnEvent`(user → dialogue `WithdrawalCleaner`), 출석 크레딧 지급 `AttendanceGrantedEvent`(credit → user `NotificationService`, ADR 0035). LLM은 dialogue 모듈 안의 `LlmGateway` 하나로만 부른다.

| 항목 | 내용 | 근거 |
|---|---|---|
| 언어·프레임워크 | Java 21, Spring Boot 4.1.2 (webmvc, data-jpa, validation, actuator) | build.gradle |
| 모듈 구조 | Spring Modulith 2.1.1, 모듈 안 레이어 패키지 | ADR 0001, 0012 |
| 코드 스타일 | public 기본 + Lombok | ADR 0029 |
| DB | PostgreSQL + Flyway(타임스탬프 버전, out-of-order), `ddl-auto: validate` | ADR 0002 |
| 캐시·토큰 | Redis (리프레시 토큰, 인증번호, 요청 횟수 제한) | ADR 0009 |
| 인증 | Spring Security + JWT(oauth2 resource server), 리프레시는 Redis | ADR 0011 |
| 응답 모양 | 성공 `{success, data}`(`ApiResponse`), 에러 `{success:false, code, message, detail}`, 에러 코드는 모듈별 enum | ADR 0030 |
| 테스트 | JUnit + Testcontainers(Postgres·Redis), H2 안 씀 | ADR 0003 |
| 포맷 | Spotless + palantir-java-format | build.gradle |
| API 문서 | springdoc(Swagger), local 프로필에서만(개발 서버 프로필도 local을 포함해 켜짐) | ADR 0019 |
| 배포 | Railway(Dockerfile) 개발 서버, 운영 DB·에셋은 Supabase, 메일은 Brevo HTTPS | ADR 0016~0020, 0024 |
| LLM | SDK 없이 RestClient·JDK HttpClient로 Anthropic·OpenAI·Jev 호출, 프롬프트는 DB 버전 | ADR 0022 |
| 음성 | TTS 공급자는 메이트마다(목소리 모델 이름으로, 비면 운영 설정 기본: 가짜 무음 · OpenAI · ElevenLabs), 28 스트리밍에 문장 단위 `audio` 이벤트, 답의 `목소리:` 줄 → 공급자 태그 | ADR 0034, 0036, 0045, 0046 |
| 스트리밍 | Spring MVC `SseEmitter` (명세 28) | ADR 0025 |
| 운영 설정 | yml 값 위에 실험실 '운영 설정'에서 바꾼 칸만 DB에서 덮어씀 (`RuntimeSettings`) | ADR 0026 |
| 콘텐츠 등록 | 모델 · 메이트 · 목소리는 관리용 API로(마이그레이션으로 넣지 않음) | ADR 0033 |

### 프로필

| 프로필 | 파일 | 언제 | 핵심 |
|---|---|---|---|
| (공용) | `application.yml` | 항상 | `capsule.*` 기본값 전부. 비밀값은 환경변수로만 |
| local | `application-local.yml` | `scripts/run-local.sh` | Docker 로컬 DB, 예시 시드(`db/seed`), Swagger 켬, 실험실 켬, Fake 카카오·메일, LLM 원문 기록 |
| shared-db | `application-shared-db.yml` | `run-local.sh --shared` (local 위에) | 공용 개발 DB(Supabase 개발 프로젝트). 앱은 Flyway를 끔 → 마이그레이션은 develop 머지 때 Actions만 (ADR 0017) |
| dev-server | `application-dev-server.yml` | Railway, `local,shared-db,dev-server` | 실제 Redis·Brevo·카카오, `CAPSULE_LLM_PROVIDER` 필수, 실험실은 `CAPSULE_LLM_LAB_ENABLED=true` + 관리자 계정(`CAPSULE_ADMIN_USERS_<아이디>`)이나 `CAPSULE_LLM_LAB_TOKEN`일 때만(기본 끔), 원문 기록 끔 |
| prod | `application-prod.yml` | 운영 | Supabase DB(Session pooler), 시드 없음, 기본값 없이 빠지면 시작 실패 |
| test | `src/test/resources/application-test.yml` | 테스트 | LLM `fake`, `memory-async: false`, 실험실 켬 |

```mermaid
flowchart LR
  dialogue -->|SessionQuery, ConnectionMessageCounter| session
  dialogue -->|CharacterQuery, MateQuery, ReactionQuery, BackgroundQuery, OutfitQuery, VoiceQuery| content
  dialogue -->|RelationQuery, RelationCommands| relation
  dialogue -->|UserQuery, UserSettingsQuery, ActiveSessionLookup| user
  dialogue -->|CreditQuery, CreditCommands| credit
  session -->|MateQuery, CharacterQuery, AvatarQuery, ReactionQuery, BackgroundQuery, OutfitQuery, UnlockQuery| content
  session -->|RelationCommands, RelationQuery| relation
  session -->|UserQuery, UserSettingsQuery, NotificationCommands, ReferralRewards, BetaFeedbackQuery| user
  session -->|CreditQuery| credit
  user -->|AvatarQuery, MateQuery| content
  user -->|CreditQuery, CreditCommands| credit
  session -.->|SessionClosingHandler, ConnectionOpeningHandler 구현| dialogue
  user -.->|ActiveSessionLookup, ConnectionOwnerLookup 구현| session
  content -.->|ConversationLookup 구현| dialogue
  user -. UserWithdrawnEvent .-> dialogue
  credit -. AttendanceGrantedEvent .-> user
```

실선은 "상대 api를 부른다", 점선 화살표(구현)는 "인터페이스는 앞 모듈에 있고 구현은 뒤 모듈"이라는 뜻이다. dialogue는 `api` 패키지가 없다(아무도 dialogue를 직접 부르지 않는다). content · relation · credit은 다른 모듈의 api를 부르지 않는다.

---

## 2. 폴더별 구조

### 최상위

| 경로 | 내용 |
|---|---|
| `src/main/java/com/capsule/` | 앱 코드. `CapsuleApplication` + 업무 모듈 6개 + `common` |
| `src/main/resources/application*.yml` | 설정 (위 프로필 표) |
| `src/main/resources/db/migration/` | Flyway 마이그레이션 `V<타임스탬프>__<모듈>_<설명>.sql`. `scripts/new-migration.sh`로만 만든다 |
| `src/main/resources/db/seed/` | 예시 데이터 (local·test·공용 개발 DB만, 운영 제외). `R__demo_content.sql`: 메이트 1 채린 · 2 서도현, 모델, 아바타. 공용 DB 맞추기도 같이 한다: 관리 API로 만든 채린이 따로 있으면 캐릭터 1을 '말포이'로 되돌리고 숨김(#263), 빈 채린 `stage_names` 채우기. 옛 '서진' 행 정리(서도현으로 · 숨김 · 지운 `seojin/` 모델 떼기)는 마이그레이션 `content_remove_old_seojin_mate`(2026-11-30). `R__demo_terms.sql`은 비어 있다(`SELECT 1`, 실제 약관은 마이그레이션) |
| `src/main/resources/prompts/` | 공통 프롬프트 시드 (`PromptSeeder`가 DB `prompt_versions`에 넣음) |
| `src/main/resources/characters/<code>/` | 메이트 대화 설정 (`chaerin` · `dohyun`). 파일 다섯: `profile.yml` 프롬프트 · `topics.yml` 소재 · `screen.yml` 화면 · `lines.yml` 고정 대사 · `quality.yml` 테스트 (ADR 0059). `CharacterContentSeeder`가 합쳐 읽어 이름으로 캐릭터 행을 찾아 DB에 넣음 |
| `src/main/resources/llm-lab/` | 실험실 화면 `index.html` (흐름 테스트 `flow.html`은 12/2에 지움: 서버에서는 가짜 카카오가 없어 안 돌았다) |
| `src/test/java/com/capsule/` | 모듈별 테스트, `ModularityTests`, `FlowE2ETest`, `SwaggerTest` |
| `http/` | IntelliJ HTTP 요청 예시: `flow.http`(전체 흐름), `llm-lab.http`(실험실) |
| `scripts/` | `verify.sh`, `new-migration.sh`, `run-local.sh`, `setup.sh`, `smoke-flow.sh` |
| `docs/product/` | 12/1 베타 PRD `prd-beta.md`, PRD 대비 진행표 `progress-beta.md` |
| `docs/specs/` | 명세 원본 `api.md`, `schema.sql`, `flow.md`, `judgment-backlog.md`(TODO(judgment) 목록), `skeleton-plan.md`(뼈대 때 기록) |
| `docs/decisions/` | ADR 0001~0055 |
| `docs/pipeline/` | 메이트 대화 파이프라인 설명서 `README.md`, 버전별 품질 점수 `CHANGELOG.md`, 결과 원본 `quality/<버전>/` |
| `.harness/` | `phase`(지금 `domain`), `zones.conf`(구역·담당표), `zones.py` |
| `.claude/` | `skills/`, `agents/reviewer.md`, `hooks/`, `settings.json` |
| `.github/` | PR 템플릿, 이슈 템플릿, `workflows/dev-db-migrate.yml`(공용 개발 DB 마이그레이션) |
| `Dockerfile`, `railway.json`, `docker-compose.yml` | 배포·로컬 DB |

### 모듈 레이아웃 규칙

모든 모듈은 같은 모양이다(ADR 0012, `.claude/skills/skeleton/references/module-layout.md`).
`api`(다른 모듈이 쓰는 유일한 입구) · `adapter`(api 구현) · `controller` · `service` · `dto` · `repository` · `domain`(JPA 엔티티, 에러 코드 enum `<모듈>ErrorCode`) · `client`(외부 호출) · `config`.

### common (공용, 담당 없음 = shared 구역)

| 패키지 | 클래스 | 하는 일 |
|---|---|---|
| config | `ApiTags`, `OpenApiConfig` | Swagger 묶음 이름과 순서 |
| response | `ApiResponse` | 성공 응답 `{success: true, data}`. 컨트롤러가 `ApiResponse.ok(dto)`를 반환. 204 · 202 '본문 없음'과 SSE 이벤트는 감싸지 않음 (ADR 0030) |
| error | `ApiException`, `ErrorCode`, `CommonErrorCode`, `ErrorResponse`, `GlobalExceptionHandler` | 에러 응답 `{success: false, code, message, detail}`. 모듈 코드는 `<모듈>/domain/<모듈>ErrorCode` enum, 공통은 `CommonErrorCode` |
| ratelimit | `RateLimiter` | Redis 고정 창 횟수 제한 (INCR + EXPIRE) |
| security | `SecurityConfig`, `AuthProperties`, `LoginUser`, `LoginUserArgumentResolver` | JWT 검증, `@LoginUser long userId`, 로그인 없이 여는 경로 목록 |
| settings | `RuntimeSettings` | 운영 설정 한 묶음: yml 값 + DB에 저장한 칸(허용 목록만). 읽기는 메모리 사본(요청 스레드는 DB를 안 읽음), 30초가 지나면 가상 스레드가 따로 다시 읽음 (ADR 0026) |
| time | `ClockConfig` | 현재 시각은 `Clock`으로만, 날짜는 한국(KST) 기준. 베타의 '하루'는 0시에 바뀐다(각 모듈이 계산, 2026-12-01 오전 5시 → 0시). 출석 크레딧 소멸만 받은 다음 날 오전 5시 |

### user (담당 성욱) — 가입·로그인·내 정보·설정·초대·알림·피드백·탈퇴 (api 1~8, 10, 24~27, 29, 30, 35, 36, 39, 42~46, 49)

| 패키지 | 주요 클래스 |
|---|---|
| api | `UserQuery`(프로필), `UserSettingsQuery`(설정 29의 값), `NotificationCommands`(단계 상승 알림), `ReferralRewards`(첫 연결 뒤 초대 보상), `BetaFeedbackQuery`(오늘 피드백을 받을 수 있는지), `ActiveSessionLookup` · `ConnectionOwnerLookup`(session이 구현), `UserWithdrawnEvent`, `UserTypes` |
| controller | `AuthController`(약관 · 이메일 · 카카오 6 + 가입 완료 49 · 토큰 · 비밀번호), `MeController`(`/api/me` 8 · 10 · 27, `/api/me/settings` 29 · 30), `ReferralController`(35 · 36 · 39), `NotificationController`(43 · 44), `FeedbackController`(42), `AlertRequestController`(45 출시 알림 · 46 메이트 공개 알림) |
| service | `AuthService`, `TokenService`(JWT 30분 + Redis 리프레시), `SignupPolicy`(베타 정원 · 가입 기기 · 내 초대 코드), `ProfileService`, `SettingsService`, `ReferralService`, `NotificationService`, `FeedbackService`, `AlertRequestService`, `MemoryService`, `PasswordResetService`, `WithdrawalService` |
| client | `KakaoClient`(`HttpKakaoClient` / `FakeKakaoClient`), `EmailSender`(`BrevoEmailSender` / `FakeEmailSender`) |
| adapter | `UserQueryAdapter`, `UserSettingsQueryAdapter`, `NotificationCommandsAdapter`, `ReferralRewardsAdapter`, `BetaFeedbackQueryAdapter` |
| domain | `User`(`users`: 생년월일 · 호칭 · 나에 대해 · 설정 jsonb · 초대 코드), `Age`(가입 14세 이상, 19세 미만 = 청소년), `Referral`(`referrals`), `Notification`(`notifications`: `STAGE_UP` · `ATTENDANCE` · `REFERRAL_REWARD`, 90일 보관), `BetaFeedback`(`beta_feedback`) |

- 그 밖의 테이블: `user_social_accounts`(카카오 계정), `terms` · `term_versions` · `user_terms`(약관 · 동의. 실제 약관 4종 `SERVICE` · `PRIVACY` · `PRIVACY_COLLECTION` 필수 + `MARKETING` 선택은 마이그레이션 `V20261129_125405__user_terms_content`로 운영에도 들어감), 엔티티 없이 JDBC로 쓰는 `signup_devices`(가입 기기, 초대 악용 막기) · `beta_waitlist`(45) · `mate_alerts`(46).
- 설정 7개(`UserSettings`: `talkFrequency` · `voiceEnabled` · `voiceVolume` · `voiceSpeed` · `pipBubble` · `defaultMode` · `pipSize`)는 `users.settings`에 바꾼 키만 저장하고 기본값은 `SettingsService`에 둔다.
- 일정 저장 · 조회(13 · 14)는 2026-11-24에 지웠다. 2026-11-29부터 남은 일정도 대화에 넣지 않고, `user_memories`는 엔티티 없이 탈퇴 때 SQL로 지우기만 한다(`UserRepository.deleteOldMemories`). dialogue의 `character_memories`(메이트가 대화에서 알게 된 사실)와는 다른 것이다.
- 호칭 · 나에 대해(10)는 저장하고 16 연결 시작 `me.honorific`로 내주지만, 대화 프롬프트는 아직 읽지 않는다.

### content (담당 성욱) — 메이트·Live2D 모델·아바타·배경·해금 콘텐츠·목소리·반응 매핑 (api 9, 31, 48, 관리용 `/internal/content/**`)

| 패키지 | 주요 클래스 |
|---|---|
| api | `MateQuery`(메이트 화면 칸), `CharacterQuery`(대화용 이름 · 모델), `AvatarQuery`, `BackgroundQuery`(메이트별 배경 목록), `OutfitQuery`(메이트별 의상 목록 · 의상 모델, ADR 0041), `UnlockQuery`(단계 사이에 열리는 해금 콘텐츠), `VoiceQuery`(메이트 목소리), `ReactionQuery`(trigger·감정 → 모션·표정), `ConversationLookup`(dialogue가 구현, 31 `hasConversation`), `ContentTypes` |
| adapter | `MateQueryAdapter`, `CharacterQueryAdapter`, `AvatarQueryAdapter`, `BackgroundQueryAdapter`, `OutfitQueryAdapter`, `UnlockQueryAdapter`, `VoiceQueryAdapter`, `ReactionQueryAdapter`, `ContentMapper`(CDN 주소 붙이기) |
| controller | `AvatarController`(9), `MateController`(31), `LoginMatesController`(48, 로그인 없이), `ContentAdminController`(`/internal/content/**`: 모델 · 메이트 등록, 모델 엔진 주소 · 아바타 · 메이트 이미지 · 목소리 · 배경 목록 · 의상 목록(ADR 0041) · 모델 바꾸기. 토큰 `CAPSULE_CONTENT_ADMIN_TOKEN`이 있을 때만 생기고 Swagger에서 숨김, ADR 0033) |
| service | `ContentAdminService`(관리용 API 쓰기: 값 검사 → 한 트랜잭션으로 SQL) |
| config | `ContentAdminSecurityConfig`(`/internal/content/**` 전용 보안 체인, `Authorization: Bearer <토큰>`) |
| domain | `CharacterEntity`(`characters` = 메이트: 한 줄 소개 · 해시태그 · 연령 등급 · 세계관 · 내 역할 · 인트로 · 단계 이름 · 준비 중 · 이미지 · 목소리), `CharacterBackground`(`character_backgrounds`, ADR 0032), `CharacterOutfit`(`character_outfits`: code · 이름 · 의상 그림 · 의상 모델, ADR 0041), `UnlockContent`(`character_contents`: 해금 표정 `EXPRESSION` · 보이스 대사 `VOICE_LINE`, 단계 2~5), `Avatar`, `Live2dModel`(`format` 기본 `ALIVING2D_V2`, 엔진 주소), `Live2dMotion`, `Live2dExpression`, `ReactionMap`(`live2d_reaction_maps`) |

`characters`에는 화면용 정보만 있다. 말투·대사·점수표는 dialogue의 `character_profiles` 등에 있다. 스터디룸(`study_rooms` · `room_backgrounds`)은 2026-11-23에 지웠다. 해금 콘텐츠 행은 아직 없다(등록 API도 없음).

### session (담당 성욱) — 홈·연결 시작/이어하기/이벤트/heartbeat/끊기/연결 기록·내 메이트·내 기록 (api 11, 16~18, 21~23, 37, 38)

| 패키지 | 주요 클래스 |
|---|---|
| api | `SessionQuery`(dialogue가 연결 · 이벤트를 읽음), `ConnectionMessageCounter`(답장 때 대화 수 +1), `SessionClosingHandler`(dialogue가 구현), `ConnectionOpeningHandler`(연결 시작 · 이어하기 때 장면 · 배경 · 의상, dialogue가 구현, ADR 0041), `SessionTypes` |
| controller | `SessionController`(`/api/home`, `/api/connections`, `/api/connections/{connectionId}/resume · events · heartbeat · end`, `GET /api/connections/{connectionId}`), `RecordController`(`/api/mates/me` 37, `/api/records` 38) |
| service | `SessionService`(연결 흐름 전부 + `@Scheduled autoCloseStale` 6시간 자동 마감), `RecordService`(37 · 38, 끝난 연결만 모음), `AwayTime`(이벤트로 자리 비움 계산) |
| adapter | `SessionQueryAdapter`, `ConnectionMessageCounterAdapter`, `ActiveSessionLookupAdapter`, `ConnectionOwnerLookupAdapter` |
| domain | `MateConnection`(테이블 `connections`: 시간 칸 4개 · 대화 수 · 배경 · `closing_line` · `notified_stage`(단계 상승 알림을 보낸 단계)), `SessionEvent`(테이블 `connection_events`), `ConnectionTimes`(프론트가 보내는 시간 4개) |
| config | `SessionProperties`, `SessionConfig` |

### relation (담당 승희) — 친밀도·해금 기록 (+ 아직 도는 호감도)

| 패키지 | 주요 클래스 |
|---|---|
| api | `RelationQuery`(`stage` 친밀도 단계, `intimacyOf` · `intimacyNow` · `previewStage` · `unlockedContentIds` · `stageReachedAt`(단계마다 처음 닿은 때, 50 `unlockedAt`), 옛 호감도 `view`), `RelationCommands`(`meet`, `settleIntimacy`, `recordUnlocks`, `applyChatScore`), `RelationTypes` |
| service | `RelationService`(규칙 적용·기록), `IntimacyPolicy`(친밀도 숫자, 상수), `AffinityPolicy`(호감도 공식), `RelationLab`(실험실 '테스트 계정' 탭: 실제 계정의 호감도 · 친밀도 단계 맞추기, 점수는 ADJUST 기록으로) |
| controller | `RelationLabController` (`/internal/llm-lab/api/relations`, 실험실 전용) |
| domain | `Relation`(`user_character_relations`: 친밀도 단계 · 누적 인정 시간 + 호감도 점수), `RelationLog`(`relation_logs`, 호감도 변화), `RelationSettlement`(`relation_settlements`, 연결당 정산 한 행) |
| config | `RelationProperties` (`capsule.relation.*`, 호감도), `RelationSettingsConfig` (운영 설정 `relation` 묶음, 테이블 `relation_settings`) |

테이블(엔티티 없이 JDBC): `relation_daily`(관계 × 하루: 인정 시간 · 대화 턴 수), `user_unlocked_contents`(열린 해금 콘텐츠).

### credit (담당 성욱) — 크레딧 (api 33, 34, ADR 0031)

| 패키지 | 주요 클래스 |
|---|---|
| api | `CreditQuery`(`current`: 오늘 남은 크레딧), `CreditCommands`(`spend` 차감, `grantInvite` 초대 지급), `AttendanceGrantedEvent`, `CreditTypes`(`Credits`, `SpendResult`) |
| controller | `CreditController` (`GET /api/credits` 33, `/api/credits/transactions` 34, `GET /api/attendance` 52, `POST /api/attendance/check-in` 53), `CreditAdminController`(`POST /internal/credit/business-grants` 운영 지급. 토큰 `CAPSULE_CONTENT_ADMIN_TOKEN`이 있을 때만, ADR 0042) |
| service | `CreditService`(사용자마다 advisory lock으로 한 줄: ① 지난 출석분 소멸 ② 조회 · 차감 · 지급. 배치 없음. 출석분 1,500은 `checkIn`(53 버튼)만, 운영 지급은 `grantBusiness`), `CreditHistoryService`(34 내역) |
| domain | `CreditGrant`(`credit_grants`: 지급 건 출석 · 초대 · 운영(`BUSINESS`), 출석분은 받은 다음 날 오전 5시 소멸), `CreditLedgerEntry`(`credit_ledger`: 지급 · 사용 내역), `CreditBusinessGrant`(`credit_business_grants`: 운영 지급 기록 누구에게 · 얼마 · 왜 · 누가) |

### dialogue (담당 승희) — 상태 반응(19), 메시지(20 · 28), 대화방(32 · 47), 에피소드(50 · 51), 평가 · 신고(40 · 41), 끊기 마무리(22), 음성, 안전, LLM 전부

가장 큰 모듈이다. 서비스 흐름과 LLM 호출, 실험실이 같이 있다.

**controller**

| 클래스 | 하는 일 |
|---|---|
| `DialogueController` | `POST /api/connections/{connectionId}/events/{eventId}/reaction`(19), `/messages`(20), `/messages/stream`(28, SSE) |
| `ChatRoomController` | `GET /api/mates/{mateId}/messages`(32 대화방 기록), `POST /api/mates/{mateId}/conversation/reset`(47 대화 초기화), `GET /api/mates/{mateId}/episodes`(50 에피소드 목록), `PUT /api/mates/{mateId}/episode`(51 에피소드 고르기) |
| `MessageFeedbackController` | `PUT /api/messages/{requestId}/rating`(40), `POST /api/messages/{requestId}/report`(41) |
| `LlmLabController` | `/internal/llm-lab/**` 실험실: 프롬프트 버전, 실험 대화방(친밀도 단계 · 에피소드 · 시작 호감도, 턴마다 호감도 변화), 플레이그라운드, 평가, 사용량, 캐릭터 설정 편집·reseed, 테스트 계정의 에피소드 보기 · 고르기(`/api/episodes`, 50 · 51과 같은 규칙). `capsule.llm.lab.enabled`일 때만 생김 |
| `SettingsController` | `/internal/llm-lab/api/settings` 운영 설정: 모든 `RuntimeSettings` 묶음(relation · dialogue · llm) 보기 · 저장. 실험실과 같은 보안, 공용 개발 DB에 인증 없이 붙은 노트북은 저장 403, 저장 로그에 바꾼 관리자 (ADR 0026) |
| `LabLoginController` | `POST /internal/llm-lab/api/login` 관리자 로그인 → 서명한 토큰. 접속 주소마다 1분 10번 · 전체 1분 30번 (ADR 0027) |

**service — 서비스 흐름**

| 클래스 | 하는 일 |
|---|---|
| `DialogueService` | 19·20·28·22의 API 규칙: 검증, 재전송, 정지 · 고급 모드 잔액 확인, 사용자 말 저장, 속도 제한, 마감(7초) 대체 대사, 저장 트랜잭션(대화 수 · 그날 대화 턴 · 크레딧 차감), 끊기 초안·저장. 베타는 메이트만 쓴다: 옛 경로(공통 프롬프트 · 말의 종류 · 점수 · 배경 고르기 · LLM 완료 대사)는 2026-11-30에 지웠다 (ADR 0051) |
| `ChatRoomService` | 대화방 = 사용자 × 메이트 하나. 32 기록(커서), 31 `hasConversation`, 47 초기화 |
| `MessageFeedbackService` | 40 답장 평가 · 41 신고(신고한 답장은 가림) |
| `SafetyGuard` | 안전: 판정(`SafetyChecker`) · 위반 기록(`safety_strikes`) · 대화 정지(24시간 안 3번 → 24시간, J-17 임시) · 거절 대사 |
| `SafetyChecker` / `PassingSafetyChecker` | 사용자 말 안전 판정 자리. 기본 구현은 아무것도 잡지 않는다 (J-17, 탐지 기준 확정 전) |
| `SceneChatPipeline` | 답장 파이프라인 (하나. `ChatPipeline` 인터페이스 · `SIMPLE`은 지움, ADR 0051 · 0054). DB 캐릭터 설정(에피소드가 있는 메이트)으로 고정 블록(시스템, 캐시) + 이번 사용자 말 앞의 상황 카드를 만들어 LLM 한 번. 지난 대화에도 캐시 지점(ADR 0047). 에피소드 설정이 없는 캐릭터는 예외 → 서비스가 LLM 없이 대체 대사 |
| `MateScene` | 메이트 답장 프롬프트 조립(고정 블록 변수 · 상황 카드 · 할 말 없을 때의 장면 소재), 답 스키마(`schema`: 구조화 출력, 표정 · 말투 · 소리는 enum, ADR 0050)와 답 나누기(`reply`: JSON 칸만, JSON이 아니면 예외 → 대체 대사. 옛 세 줄 글 파서는 지움, ADR 0054). LLM을 부르지 않는 순수 함수 |
| `EpisodeService` | 에피소드 목록 · 고르기(50 · 51). `open`: 16 연결 시작 · 17 이어하기 때 장면을 연결에 고정하고 그 장면의 배경 · 의상 code를 돌려줌(`ConnectionOpeningAdapter`, ADR 0041). `forConnection`: 이 연결의 장면. 50 항목마다 `background` · `outfit` · `place` · `summary` · `sampleLine` · `unlockedAt`(`RelationQuery.stageReachedAt`). 테이블 `mate_episode_choices`(51 고른 장면) · `mate_connection_episodes`(연결 장면) |
| `MemoryKeeper` | 매 턴 뒤 기억 정리: 무시·추가·고치기·지우기 결정 + 한 줄 쓰기, 20개 넘으면 하나 버림 |
| `ReplyStream` | 스트리밍 중 지금까지의 대사 (`partial`): 구조화 출력 JSON의 `line` 칸을 지금까지 온 만큼 (옛 세 줄 · `"reply"` 형식은 지움, ADR 0054) |
| `VoiceStreams` · `VoiceStream` · `TtsSegmenter` · `SpeechText` | 음성: 설정 `voiceEnabled` · 말 빠르기 · 메이트 목소리를 모아 스트림을 열고, 흘러오는 글을 문장(첫 조각은 쉼표) 단위로 잘라 읽기용으로 다듬어 TTS에 넘기고 순서대로 `audio` 이벤트로 보냄 (ADR 0034) |
| `ReactionWriter` | 상태 반응 대사를 LLM으로 (`usesLlm`: 설정의 trigger이고 메이트 설정이 있는 캐릭터만, `generate`) |
| `ClosingWriter` | 끊기 때 연결 흐름 카드(`recap`). 마무리 한마디는 LLM이 아니라 미리 쓴 대사(`DialogueService.draft`) |
| `FixedLines` | `fixed.lines.yml`의 공통 고정 대사·상황 설명·대체 대사 |
| `CharacterContents` | DB 캐릭터 설정 읽기(30초 캐시), 상황 대사를 순서대로 돌려 쓰기(`next`) |
| `PromptService` | 프롬프트 레지스트리: 실험 고정 버전 → 캐릭터 전용 ACTIVE → 공통 ACTIVE, `{{변수}}` 채우기 |
| `PromptVars` | 프롬프트 변수, 대화록, LLM 대화 턴 만드는 공통 함수 |
| `WithdrawalCleaner` | `UserWithdrawnEvent`를 받아 대화·기억 · 에피소드 선택 · 연결 장면 삭제 (`llm_usages`는 비용 근거라 남김) |

**service — 실험실**

| 클래스 | 하는 일 |
|---|---|
| `LabService` | 서비스와 같은 파이프라인을 실험 조건(`LabConfig`: 공급자·모델·프롬프트 버전 고정)으로 부름. 실제 사용자 데이터는 안 건드림 |
| `LabVoiceService` | 실험실 '음성' 탭 (ADR 0045): 요청마다 공급자(가짜 · OpenAI · ElevenLabs)를 새로 만들어 한 번 읽음. 모델 · 목소리 · 빠르기 · stability · similarity · style · speaker boost · 언어 코드 · 태그를 바꿔 듣고, 메이트 답 원문의 목소리 줄을 그 메이트 태그로 바꿔 봄. 서비스 TtsClient · 운영 설정은 그대로 |
| `EvalService` | 골든 대본을 여러 번 돌리고 LLM 심사관(`EVAL_JUDGE`) + 사람 점수로 비교 |
| `QualityService` | 캐릭터 품질 테스트: `quality.yml` 대본을 에피소드마다 돌리고 코드 검사 + 심사관 점수 (`POST /internal/llm-lab/api/characters/{id}/quality`) |

**client — LLM · 음성 호출**

| 클래스 | 하는 일 |
|---|---|
| `LlmGateway` | LLM 호출의 유일한 입구. 용도(`LlmPurpose`) → 공급자·모델·토큰 한도, 재시도·대체 공급자, 마감 확인, 호출마다 `llm_usages` 기록 |
| `LlmProvider` | 공급자 인터페이스. 구현: `AnthropicProvider`, `OpenAiProvider`, `JevProvider`(결정 전용), `FakeProvider`(키 없이 같은 형식) |
| `Decider` | 결정 입구: 상태 글 + 보기가 정해진 질문 → 보기 하나 + 확신도. `DECIDE` 용도로 보냄 |
| `Llm` | 공통 타입 `SystemBlock(text, cache)`, `ChatTurn`, `Result`, `Usage`, `Price`, `DEFAULT_PRICES`(Claude 가격) |
| `LlmHttp`, `LlmJson`, `LlmCallException` | HTTP·SSE 읽기, JSON, 재시도 가능 여부 |
| `LangfuseExporter` | 호출마다 Langfuse로 generation 하나 (ADR 0038, `LlmGateway`의 기록 자리에서). 키가 없으면 아무것도 안 함. 서비스 호출은 `capsule.llm.langfuse.app=true`일 때만 |
| `TtsClient` | 글 → 음성. 구현: `FakeTtsClient`(기본, 글자 수만큼 무음 mp3, 비용 없음), `OpenAiTtsClient`(`/audio/speech`, 받는 대로 넘김, 키는 `OPENAI_API_KEY`), `ElevenLabsTtsClient`(`/v1/text-to-speech/{voice}/stream`, 키는 `ELEVENLABS_API_KEY`, v3 · v4 모델이면 목소리 태그를 글 앞에, ADR 0045). 서비스 빈은 `RoutingTtsClient`(ADR 0046): 키가 있는 공급자를 다 들고 모델 이름으로 고름(`eleven_` → ElevenLabs, 그 밖 → OpenAI, 비면 기본). `accepts(model)`: 그 모델의 공급자를 이 서버에서 쓸 수 있는지(아니면 메이트 칸을 무시하고 기본) |

**config**

| 클래스 | 하는 일 |
|---|---|
| `DialogueProperties` | `capsule.dialogue.*` |
| `LlmProperties` | `capsule.llm.*` (routes, models, prices, thinking) |
| `TtsProperties`, `TtsConfig` | `capsule.tts.*`(yml에 없고 기본값은 코드: `provider` fake · `model` gpt-4o-mini-tts · `voice` coral · `wait-after-done` 30s). 켜려면 환경변수 `CAPSULE_TTS_PROVIDER=openai`, ElevenLabs는 `=elevenlabs` + `ELEVENLABS_API_KEY` + `CAPSULE_TTS_ELEVENLABS_VOICE`(`capsule.tts.elevenlabs.*`: 모델 eleven_v4_turbo · stability 0.5 · similarity-boost 0.75 · style 0 · speaker-boost true · language-code 비움). `provider`는 기본 공급자(모델이 빈 메이트)이고 이것만 키를 시작에서 검사. 다른 공급자는 키가 있으면 켜져 메이트 모델로 고름. 시작 로그 "음성 공급자: 기본 …, 메이트가 고를 수 있는 것 […]". 시작할 때 정해진다(운영 설정 아님) |
| `PromptSeeder` | 시작할 때 `prompts/` 파일 본문이 DB에 없으면 새 ACTIVE 버전으로 |
| `CharacterContentSeeder` | 시작할 때 `characters/<code>/`의 다섯 파일을 합쳐 읽고, 파일 전체 해시가 DB와 다르면 다시 불러옴(ADR 0047 · 0059). 실험실에서 고친 설정(`lab_edited_at`)은 덮지 않고 실험실에 "파일에 새 버전"을 띄운다 |
| `LabSecurityConfig` | 실험실 보안: `X-Lab-Token`에 관리자 로그인 토큰 또는 고정 토큰. 둘 다 설정이 없을 때만 이 컴퓨터(loopback)에서. 프록시 뒤에서 둘 다 없이 켜면 시작 실패 |
| `AdminProperties`, `LabAdmins` | 관리자 계정(`capsule.admin.users`, 환경변수 `CAPSULE_ADMIN_USERS_<아이디>`, `{bcrypt}`/`{noop}`)과 로그인 토큰 발급 · 확인. 비밀번호를 바꾸면 그 전 토큰은 무효 (ADR 0027) |
| `DialogueSettingsConfig` | 운영 설정 `dialogue` · `llm` 묶음(테이블 `dialogue_settings`): 바꿀 수 있는 칸 목록과 범위 검사. API 키 · 주소 · `log-content` · `lab`은 열지 않음 |

**adapter**: `SessionClosingAdapter`(session의 `SessionClosingHandler`를 `DialogueService.draft/close`로), `ConnectionOpeningAdapter`(session의 `ConnectionOpeningHandler`를 `EpisodeService.open`으로), `ConversationLookupAdapter`(content의 `ConversationLookup`을 `ChatRoomService.hasConversation`으로).

**domain / repository (테이블)**

| 테이블 | 엔티티·리포지토리 | 내용 |
|---|---|---|
| `conversations` | `Conversation` | 사용자 × 메이트 대화방 하나 |
| `chat_messages` | `ChatMessage` | 대화방 원문. 연결이 끝나도 남는다(32). `request_id` UNIQUE, 사용자 말에 `input_type`(TEXT · QUICK · VOICE. 옛 `signal` 칸은 안 씀), 답장에 `mode`(BASIC · ADVANCED) · `rating` · `voice_charged` · `aside`(표정 · 지문, 다음 턴 LLM 메시지에 그대로). 카드에 넣으면 `recapped_at`, 신고 · 초기화로 가리면 `hidden_at` |
| `conversation_recaps` | `ConversationRecap` | 지난 연결 흐름 카드 (최근 2장) |
| `character_memories` | `CharacterMemory` | 메이트가 아는 사실 (최대 20개, 1~80자) |
| `chat_reports` | `ChatReport` | 답장 신고 (41) |
| `safety_strikes` | `SafetyStrike` | 안전 위반 기록 (사용자 · 연결 · 요청 · 종류) |
| `mate_episode_choices`, `mate_connection_episodes` | `EpisodeChoiceRepository` (JDBC) | 사용자가 고른 장면(51) / 연결마다 고정한 장면(16 · 17) |
| `character_profiles`, `character_lines`, `character_scores`, `character_habits` | `CharacterContentRepository` (JDBC, 문서 하나처럼 읽고 씀) → `CharacterContent` DTO | 캐릭터 설정: 페르소나·규칙·표정·관계 단계별 말투·로어북(`lore` jsonb)·에피소드 / 상황별 미리 쓴 대사. `character_scores` · `character_habits`(옛 점수표 · 말버릇)는 2026-12-02부터 읽지도 쓰지도 않는다(설정을 다시 쓰면 CASCADE로 비워짐, 테이블 삭제는 따로 마이그레이션) |
| `prompt_versions` | `PromptVersion`, `PromptKey` | 프롬프트 본문 버전 (DRAFT·ACTIVE·ARCHIVED) |
| `dialogue_settings` | `RuntimeSettings` (JDBC) | 운영 설정 `dialogue` · `llm`에서 바꾼 칸 (ADR 0026) |
| `llm_usages` | `LlmUsage` | LLM 호출 기록: 용도·공급자·모델·토큰·비용·지연·TTFT·프롬프트 버전 |
| `llm_lab_sessions`, `llm_lab_turns`, `llm_eval_cases`, `llm_eval_runs`, `llm_eval_results` | `LabSession`, `LabTurn`, `EvalCase`, `EvalRun`, `EvalResult` | 실험실·평가 |

### 리소스: 프롬프트와 캐릭터 설정

| 파일 | 프롬프트 키 | 쓰는 곳 |
|---|---|---|
| `prompts/mate.system.md` | `MATE_SYSTEM` | 메이트 답장 · 상태 반응(19)의 고정 블록 틀(정체성 · 지금 장면 · 장면 말투 · 규칙 · 답 형식. '대화' 단락 · 말하는 예는 v10에서 뺌, ADR 0057). 둘이 같은 블록이라 캐시를 같이 쓴다 (ADR 0047) |
| `prompts/summary.system.md` | `SUMMARY_SYSTEM` | 끊기 때 연결 흐름 카드 |
| `prompts/eval.judge.md` | `EVAL_JUDGE` | 실험실 평가 심사관 |
| `prompts/fixed.lines.yml` | `FIXED_LINES` | 공통 고정 대사(`reactions`), 대체 대사(`fallbacks.reply`, `fallbacks.closing`) |

옛 프롬프트 `chat.system` · `chat.context`(설정 없는 캐릭터의 답장), `reaction.system`(설정 없는 캐릭터의 반응), `closing.system`(LLM 완료 대사)은 2026-11-30에 지웠다 (ADR 0051). DB `prompt_versions`에 남은 그 키의 행은 읽지 않는다.

`characters/<code>/`(채린 · 서도현)는 파일 다섯(ADR 0059). `profile.yml`: `version`, `characterName`, `speaker`, `safety`, `expressions`, `voice`, `bible`, `rules`(늘 켜 두는 것 + 그 상황에서 하는 식: AI 질문 · 만남 · 고백 · 알려 달라는 말), `lore`(설정 카드만), `episodes`(에피소드마다 `code` · `title` · `unlockStage` · `prompt` · `tone` · `lore`). `topics.yml`: 에피소드 code → 할 말 없을 때 꺼내는 소재(ADR 0042). `screen.yml`: 에피소드 code → `background` · `outfit`(배경 · 의상 code, ADR 0041) · `place` · `summary` · `sampleLine`(50 화면 문구) · `intro`(16 도입 글). `lines.yml`: 단계마다 첫마디 · 마무리 2~3줄, 말 걸기 · 자리 비움 · 복귀 · 대체 대사. `quality.yml`: `examples`(대화 예시 6쌍, v10부터 베낌 측정에만) + 품질 테스트 대본(`turns`의 `@IDLE` · `@AWAY` · `@RETURN`은 19 반응 턴). 시더가 합친 모양은 `CharacterContentSeeder.ProfileFile`. `expressionGuide` · `habits` 칸은 없다(ADR 0053 · 0047). 칸 설명은 각 파일 머리 주석.
문구를 git에서 고치면 앱 시작 때 파일 본문 해시(`content_hash`)가 달라 다시 들어간다(`version`은 번호만 올리고 내력은 같은 폴더 `CHANGELOG.md`, ADR 0047). 실험실 저장은 해시를 비우고 `lab_edited_at`을 찍는다: 실험실이 켜진 서버에서만 파일로 안 덮는다. 말투는 에피소드의 `tone`뿐이다(친밀도 단계별 `stageTones`는 지움, ADR 0054). `scores` 칸은 두 메이트 파일 모두 없고 점수를 매기는 코드도 없다(ADR 0051).

---

## 3. 파이프라인

### 공통: LLM 용도와 모델 (`capsule.llm.routes`)

| 용도 (`LlmPurpose`) | 등급 | Anthropic | OpenAI | max-tokens | 부르는 곳 |
|---|---|---|---|---|---|
| CHAT | smart | claude-sonnet-5-5 | gpt-5 | 800 | `SceneChatPipeline`. 고급 모드는 `capsule.llm.advanced-model`(비면 같은 모델, J-16) |
| REACTION | smart | claude-sonnet-5-5 | gpt-5 | 800 | `ReactionWriter`. CHAT과 같은 모델이라 고정 블록 캐시를 같이 쓴다 (2026-12-01, 전엔 fast) |
| SUMMARY | fast | 〃 | 〃 | 600 | `ClosingWriter.recap` |
| CLOSING | fast | 〃 | 〃 | 400 | 부르는 곳 없음 (LLM 완료 대사는 2026-11-30에 지움, ADR 0051. 용도 값은 `llm_usages` CHECK · 저장된 운영 설정 `routes` 때문에 남김) |
| MEMORY | fast | 〃 | 〃 | 300 | `MemoryKeeper` 한 줄 쓰기 |
| DECIDE | fast (또는 Jev `jev-1.13.0`) | 〃 | 〃 | 200 | `Decider` ← `MemoryKeeper` (기억 정리). 답장 앞뒤의 결정 호출(`FactPicker` · `ChatReplier` · `BackgroundPicker`)은 2026-11-30에 지움 |
| EVAL_JUDGE | judge | claude-opus-5-5 | gpt-5 | 600 | `EvalService` (`QualityService`도 이걸로) |

`LlmGateway.complete` 순서:
1. 공급자 순서 = 실험 고정 공급자 하나, 아니면 [용도 공급자(DECIDE→jev 등) → 기본 공급자 `capsule.llm.provider` → `fallback-provider`] 중복 제거.
2. 매 시도 전에 `LlmContext.deadline`(서비스는 지금+`llm-budget`)이 지났으면 새 호출을 시작하지 않는다.
3. 429·5xx·연결 오류만 같은 공급자로 `max-retries: 1`번, `retry-backoff: 300ms` 쉬고 다시.
4. 거절(refusal)은 다른 공급자로 넘기지 않고 바로 실패(→ 대체 대사).
   - 스트리밍(28)은 화면에 대사 · 지문이 한 번이라도 나간 뒤 실패하면 재시도 · 대체 공급자 없이 바로 실패(→ 대체 대사). 같은 글을 처음부터 다시 흘리면 화면이 되감기고 비용이 두 배라서. 숨긴 칸(표정 줄)만 온 때는 3 · 1 순서대로 넘어간다. 화면에 나갔는지는 받는 쪽(`Llm.TextSink.shown`, `DialogueService.streamed`)이 안다 (ADR 0044)
5. 성공·실패 모두 `llm_usages`에 한 행. 비용은 `capsule.llm.prices` 또는 `Llm.DEFAULT_PRICES`. 원문은 `log-content`가 true이거나 실험실·평가일 때만.
6. HTTP 한 번의 한도는 `http-timeout: 30s`. 명세의 마감(`llm-budget` 7초)은 서비스(`DialogueService`)가 따로 지킨다.

### 20 메시지 전송

```mermaid
sequenceDiagram
  participant C as DialogueController
  participant S as DialogueService
  participant P as SceneChatPipeline
  participant G as LlmGateway
  participant Ses as session.api
  participant Rel as relation.api
  participant Cr as credit.api
  C->>S: send = accept + reply
  S->>S: accept: 연결 검증, 재전송 확인, 정지 · 고급 모드 잔액, 사용자 말 저장, 속도 제한
  S->>S: SafetyGuard.violation (위반이면 LLM 없이 거절 대사)
  S->>P: reply (7초 안, 가상 스레드. 에피소드 설정이 없는 캐릭터면 예외 → 대체 대사)
  P->>G: CHAT [mate.system] + 이번 연결 30개(19 반응 대사 포함) + [상황 카드 + 이번 말] + 스키마 → {표정, 말투, 소리, 말, 지문}
  P-->>S: ChatOutcome (대사, 표정, 지문은 trace aside)
  S->>Ses: countReply (트랜잭션, 연결 행 잠금)
  S->>Rel: applyChatScore(0점) (relation 행 잠금, 그날 대화 턴 +1)
  S->>S: 답장 저장, 위반 기록, 감정 → 모션·표정
  S->>Cr: spend (고급 30 · 보이스 20 · 둘 다 50, LLM 답장일 때만)
  S-->>C: MessageResponse
  S-)S: MemoryKeeper.afterTurn (따로, 마감 없음)
```

**① 받기 — `DialogueService.accept`**
1. 연결 확인: 남의 연결·없으면 404 `CONNECTION_NOT_FOUND`, 끝났으면 409 `CONNECTION_ENDED`, 메이트가 다르면 400 `CHARACTER_NOT_IN_SESSION`.
2. 대화방(`conversations`)이 없으면 만든다(`insertIfAbsent`).
3. 재전송 확인(한도 검사보다 먼저): 같은 `requestId`의 답장이 있으면 그대로 돌려준다. 사용자 말만 있으면 "처리 중".
4. 안전 정지 중이면 403 `CHAT_SUSPENDED`(`detail.until`).
5. 고급 모드(`mode: ADVANCED`)면 LLM 전에 잔액을 본다. 30 미만이면 아무것도 저장하지 않고 409 `CREDIT_INSUFFICIENT`.
6. 사용자 말을 `chat_messages`에 바로 저장(`saveAndFlush`, `input_type` 포함). 같은 `requestId`가 동시에 오면 늦은 쪽은 UNIQUE에 걸려 "처리 중"이 된다.
7. 속도 제한: `RateLimiter.tryAcquire("rate:chat:{userId}", 30, 1m)`. 넘으면 방금 저장한 사용자 말을 지우고 429 `TOO_MANY_REQUESTS`. 재전송은 세지 않는다.

**② 답하기 — `DialogueService.reply` → `answer`**
1. 입력(`ChatInput`) 모으기: 메이트, 닉네임, 친밀도 단계(`RelationQuery.stage`, 1~5), 지난 연결 카드(최근 2장), 아는 사실 · 기억 후보(`MemoryKeeper`), 이번 대화, 이번 말, 이 연결의 에피소드(`EpisodeService.forConnection`: 16 연결 시작(`ConnectionOpeningHandler.open` → `EpisodeService.open`)이 정하고 끝날 때까지 그대로, `mate_connection_episodes`. 행이 없는 옛 연결만 첫 인사 · 답장이 정함).
2. 안전: `SafetyGuard.violation(content)`. 위반이면 LLM을 부르지 않고 거절 대사(`capsule.dialogue.safety.refusal-line`)로 답하고, 저장 때 `safety_strikes`에 남긴다. 기본 판정(`PassingSafetyChecker`)은 아무것도 잡지 않는다(J-17).
3. `SceneChatPipeline.reply`를 `llm-budget`(7초) 안에서 부른다. 이때 DB 트랜잭션은 열지 않는다. 고급 모드면 `withChatModel(advanced-model)`. 말의 종류 · 점수는 매기지 않는다(I-1, ADR 0039. 그 코드는 2026-11-30에 지움, ADR 0051).
4. `SceneChatPipeline.reply` (에피소드가 있는 캐릭터 설정이 없으면 예외 → 5의 대체 대사. 2026-11-29 옛 장면 구조, 2026-11-30 공통 프롬프트 `SimpleChatPipeline` 삭제):
   - 프롬프트 `MATE_SYSTEM`을 `PromptService.resolve`로 고른다. 답장 전에 도는 LLM은 없다: 기억 · 로어북은 코드가 키워드로 고른다(`MateScene`).
   - 시스템 블록 1 (캐시 O): `mate.system`에 `MateScene.systemVars` — 정체성(`bible`), 지금 장면(`episodes[].prompt`), 장면 말투(`tone`), 매체 사실 한 문장(상대에게는 얼굴과 목소리만 간다), 규칙(안전 · 사실만) — '대화' 지시 단락(ADR 0042)과 대화 예시 한 벌(ADR 0055)은 v10에서 뺐다(지시는 답을 평균으로 눌렀고 예시는 틀 · 소품을 베꼈다, ADR 0057), 답 형식(`MateScene.format`: 칸마다 무엇을 쓰는지 · 고를 값의 이름만. 언제 쓰는지 설명은 뺌, ADR 0053). 답은 구조화 출력(`MateScene.schema`, ADR 0050): `{expression, voice, sound, line, narration}`, 표정 · 말투 · 소리는 그 메이트 목록 안(enum, 공급자가 막음), 말이 지문보다 먼저 만들어진다. Anthropic `output_config.format`, OpenAI `response_format`(strict).
   - 상황 카드 (`MateScene.card`, 이번 사용자 말 앞에 붙임): 지시 없이 사실만 — 상대 이름(오늘 기분 줄은 v5에서 뺌, ADR 0053) / 아는 사람 · 하다 만 이야기 · 떠오른 기억(날짜엔 오늘과의 거리 "11/30(오늘)") / 로어북(상대 말에 키워드가 걸린 설정 카드 최대 3장. 한 글자 키는 낱말로 홀로 있거나 조사가 붙었을 때만) / 지난 만남 / 정책이 준 사실 줄(`ChatInput.Policy.facts`, 조건이 맞는 턴에만, ADR 0057): 넘겨진 질문("네가 물은 '…'에 상대는 답 대신 웃기만 했다"), 방금 먼저 건 말, 상대가 꺼내 둔 얘기, 화제를 돌릴 때의 "네 쪽 얘기: …", 말 걸기의 "지금 네 쪽: …". v5의 힌트 줄(`hints`) · 할 말 없을 때의 소재 줄(`quiet`)은 v10에서 뺐다. 카드에는 지시도 대화 예시도 없다. 시스템 블록에 두면 매 턴 바뀌어 그 뒤 대화가 캐시되지 않아 사용자 말 앞으로 옮겼다(ADR 0047).
   - 이번 연결 대화(`PromptVars.turns`, 최근 30줄): 19 반응 대사 · 16 첫마디도 CHARACTER 줄로 들어간다(메이트가 건 말을 안다, 앞에 "(방금 일어난 일: …)" 사용자 차례). 상황 줄 없는 메이트 말이 첫 줄이면 "(연결됨)" 사용자 차례를 앞에. 끝에서 네 번째 메이트 턴에 캐시 지점(`cacheHistory`, `NARRATED` 3 + 1): 그 앞은 다음 턴에도 같아서 고정 블록 + 지난 대화를 캐시에서 읽는다(최근 메이트 턴 3개는 지문까지 들어가 다음 턴에 하나씩 달라짐).
   - 메시지: 이번 연결 최근 `max(MateScene.HISTORY 30, history-lines)`개(앞 답장은 표정 · 말, 최근 메이트 답 3개만 지문 · 목소리 줄까지, `chat_messages.aside`) + 이번 말. `LlmPurpose.CHAT`.
   - 결과 해석(`MateScene.reply`, JSON 칸만): `line`은 대사(`content`, 말 속 `*…*`는 떼기만 한다, `MateScene.spoken`), `narration`은 말풍선 위(지문 턴이 아니면 스키마가 빈 값만 허용 → null, `MateScene.narrate`), `표정`은 목록 안이면 그대로 · 없거나 밖이면 null(얼굴 그대로, `MateScene.expression`, 반응과 같음, ADR 0044). 대사가 없으면 예외 → 대체 대사. 스트리밍(28)은 `reply {content, narration}`.
5. 마감 초과·실패·에피소드 설정 없음이면 대체 대사: 캐릭터 설정의 `REPLY_FALLBACK` 대사(순서대로) → 없으면 `fixed.lines.yml`의 `fallbacks.reply`. 이때 크레딧은 깎지 않는다.
6. 배경은 16에서 정한 장면 배경 그대로다(ADR 0041). 답장마다 결정 모델이 고르던 `BackgroundPicker`(ADR 0032)는 지웠고 응답 `background`는 늘 null(ADR 0051).
7. 저장 트랜잭션 하나 (잠금 순서 연결 → relation → 대화 → credit, 끊기와 같음):
   - `ConnectionMessageCounter.countReply`부터: 진행 중이면 연결의 대화 수 +1(연결 행 잠금). 그사이 연결이 끝났으면 롤백하고 409 `CONNECTION_ENDED`.
   - `RelationCommands.applyChatScore`(늘 0점): 그날 대화 턴 +1(`relation_daily.chat_turns`, 친밀도 절반 규칙). 호감도는 바뀌지 않는다.
   - 답장을 `chat_messages`에 저장(`mode`), 위반이면 `safety_strikes`.
   - 크레딧(`CreditCommands.spend`): LLM 답장일 때만 고급 30 · 보이스 20 · 둘 다 50을 한 줄로. 둘 다인데 모자라면 고급 몫만, 고급인데 모자라졌으면 409로 되돌림, 보이스만 모자라면 깎지 않는다.
   - 감정 → 모션·표정: `ReactionQuery.pick(characterId, 감정)`(`live2d_reaction_maps`). 행이 없으면 동작 없음.
8. 응답 뒤 기억 정리(`MemoryKeeper.afterTurn`)를 별도 가상 스레드에서 돈다(`memory-async`, `memory-enabled`).

같은 `requestId`가 처리 중이면(`awaitAnswer`): 먼저 온 요청이 사용자 말을 저장한 시각부터 `in-flight-wait`(35초, #301)까지 `in-flight-poll`(200ms)마다 답장이 저장됐는지 본다. 지나도 없으면 이 요청이 이어서 답한다. 둘 다 답하면 먼저 저장된 답장 하나만 남는다(UNIQUE). 재전송 응답에는 감정·모션·delta를 다시 싣지 않는다.

### 28 스트리밍 (SSE)과 음성

`DialogueController.stream`:
1. `DialogueService.accept`를 스트림을 열기 전에 부른다. 여기서 나는 오류(404·409·403·400·429)는 보통 JSON 에러 응답이다.
2. `DialogueService.withVoice`: 요청 `tts` + 설정 `voiceEnabled` + 크레딧(보이스 20, 고급이면 50)이 되면 이번 턴 음성을 켠다.
3. `SseEmitter`(90초 한도: 답장 + 남은 음성)를 열고 가상 스레드에서 `DialogueService.reply(accepted, onReply)`를 돈다.
4. 이벤트: `reply` `{content}`(지금까지의 대사 전체, 조각이 아님) 여러 번 → `done`(20과 같은 `MessageResponse`) → 음성을 켰으면 그사이 `audio` 조각(문장 단위 mp3, `seq` 순서 = 재생 순서) → `audio_end` → 끝. 스트림 도중 오류는 `error`(`ErrorResponse`).
5. 사용자가 연결을 끊어도 답장은 끝까지 만들어 저장한다. 같은 `requestId`로 다시 보내면 받는다.

음성(ADR 0034 · 0036): `VoiceStreams`가 설정(빠르기)과 메이트 목소리(`VoiceQuery`: `tts_voice` · `tts_model` · `tts_instructions`, 비면 `capsule.tts.*` 기본값)로 `VoiceStream`을 연다. `TtsSegmenter`가 흘러오는 글을 문장 끝(. ! ? … ~ 줄바꿈)에서 자르고 첫 조각만 쉼표에서도 자른다. `SpeechText`가 지문 · 이모지 · 자모만 있는 말을 뺀다. 조각은 한 줄로 TTS에 넘긴다. `done` 뒤 `wait-after-done`(30초)까지 남은 음성을 기다린다. 스트림 도중 실패해 `done`이 대체 대사(`fallback`)면 `VoiceStream.finishInstead`: 아직 안 만든 원래 답 조각은 버리고 대체 대사를 처음부터 읽는다(이미 보낸 조각은 되돌릴 수 없음, ADR 0044). 19 상태 반응도 `tts`면 대사 전체를 mp3 하나로(`speakOnce`, 20 크레딧).

목소리 태그(ADR 0045 · 0050): 메이트 설정에 `voice`(말투 · 소리 태그 목록)가 있으면 답 스키마에 `voice` · `sound` 칸이 붙는다(빈 값 + 태그 enum, 목록 밖은 공급자가 막음). 스트리밍 중 `line` 칸이 시작되면(앞 칸이 다 옴) `MateScene.voiceLine`이 두 칸을 꺼내 `Partial.voice`(화면에는 안 나감)로 넘기고, `VoiceStream`이 한 번 `Voice.pick`(태그 그대로 맞춤, 옛 '목소리:' 줄의 이름도 받음)해 말투는 모든 조각, 소리는 첫 조각의 `Speech.tags`에 싣는다. 태그를 붙일지는 공급자가 정한다(ElevenLabs v3 · v4만). 대체 대사로 바뀌면 태그를 버린다. 다음 턴 프롬프트에서 목소리 줄은 최근 메이트 답 3개에만 남긴다(형식 유지, 지문과 같은 규칙 `PromptVars.NARRATED`. 더 앞 답들은 같은 목소리를 되풀이하지 않게 뺌). 메이트 목소리 행이 지금 공급자 것이 아니면(`TtsClient.accepts`) 통째로 기본값.

`DialogueService.streamed`의 상태 규칙 (`state`: 0 = 첫 대사 전, 1 = 흘려 보내는 중, 2 = 대체 대사로 넘어감):
- 공급자가 스트리밍으로 원문을 넘길 때마다 `ReplyStream.partial`로 지금까지의 대사를 꺼낸다(구조화 출력 JSON의 `line` 칸을 지금까지 온 만큼, ADR 0050. 옛 세 줄 · `"reply"` 형식은 ADR 0054에서 지움). 대사가 먼저, 지문은 뒤에 채워진다. 표정은 `done`에서(답의 표정 칸). 비었거나 직전과 같으면 보내지 않는다.
- 첫 대사가 오면 0 → 1. 1이면 계속 보낸다.
- `llm-budget`(7초)이 지났는데 아직 0이면 0 → 2로 바꾸고 대체 대사로 답한다. LLM 호출은 끝까지 돌고 기록되지만 그 뒤 온 글은 보내지 않는다.
- 마감 안에 첫 대사가 왔으면(1) 끝까지 기다린다. 이미 보인 글을 대체 대사로 바꾸지 않기 위해서다. 상한은 LLM `http-timeout`(30초).
- 화면 쓰기 실패는 LLM 실패로 바꾸지 않는다(다른 공급자 재호출 비용 방지).
- 재전송·처리 중 대기는 `onReply`를 부르지 않는다: `reply` 이벤트 없이 `done`만 간다.
- 알려진 경계: 원래 요청의 스트림이 35초(`in-flight-wait`, #301)를 넘기면 그사이 온 재전송이 LLM을 한 번 더 부른다. 데이터는 하나만 남고 비용만 한 번 더 든다(실측 전체 1.8~2.5초라 드묾).

### 16 연결 시작 · 18 상태 이벤트 · 19 반응 · 21 heartbeat

**16 연결 시작 (`SessionService.start`) · 17 이어하기 (`SessionService.resume`)** — LLM 없음
- 메이트가 없거나 꺼졌으면 404 `MATE_NOT_FOUND`, 준비 중 · 모델 없음이면 409 `MATE_COMING_SOON`, 온보딩 전이면 403 `ONBOARDING_REQUIRED`, 진행 중 연결이 있으면 409 `CONNECTION_ALREADY_IN_PROGRESS`.
- 만 19세 미만이면 그날(0시 기준) 남은 3시간을 계산해 0이면 403 `MINOR_DAILY_LIMIT`.
- `RelationCommands.meet`(관계 행이 없으면 만듦) 뒤 응답: 메이트 · 내 모습 · 설정(`UserSettingsQuery`) · `firstMeet` · 인사 반응(첫마디 대사 + 그 대사의 표정, 없으면 `GREETING`의 표정) · 청소년 남은 시간 · 친밀도 단계 · 크레딧 · 배경 목록과 지금 배경 · `episode` · `outfit`.
- 장면 · 배경 · 의상(ADR 0041): 연결 행을 만든 직후 같은 트랜잭션에서 `ConnectionOpeningHandler.open`(dialogue `EpisodeService.open`)이 장면을 연결에 고정하고 그 장면의 배경 · 의상 code를 준다. 배경은 연결의 지금 배경으로 저장, 의상은 `OutfitQuery.find`로 찾아 의상 모델이 있으면 `mate`의 모델이 그 모델이 된다.
- 첫마디(`greeting.line`): 같은 `open`이 그 장면이 열리는 단계의 미리 쓴 GREETING 대사를 고르고(사용자마다 순서대로), 19 반응과 같은 꼴로 대화에 저장한다(`EpisodeService.saveGreeting`, `reaction` = `GREETING`, 요청 id는 연결마다 고정). 첫 답장이 다시 인사하지 않게(ADR 0053). 32에는 안 나간다.
- 17 이어하기도 같은 `open`을 다시 불러 같은 장면 · 의상을 준다(이미 고정한 장면 그대로, 첫마디 행은 이미 있으면 그대로).

**18 상태 이벤트 (`SessionService.recordEvent`)** — LLM 없음
- 타입: `PRESENT` · `AWAY` · `RETURN` · `IDLE_TALK`(말 걸기 타이머, J-20). 다른 값은 400 `INVALID_EVENT`. 카메라 판정은 프론트가 한다(서버는 상태만 받음).
- 같은 타입·같은 시각이면 재전송: 저장 없이 처음 반응을 돌려준다. 연결 시작보다 앞선 시각은 시작 시각으로 맞춘다.
- 응답의 반응: `PRESENT`는 없음, `AWAY`는 몇 번째 자리 비움인지가 강도, `RETURN`은 그대로, `IDLE_TALK`는 trigger `IDLE`. `ReactionQuery.pick`으로 표정.
- 이벤트는 호감도 · 친밀도를 바꾸지 않는다.

**19 상태 반응 (`DialogueService.react`)**
- trigger: `IDLE_TALK` → `IDLE`, 나머지(`PRESENT` · `AWAY` · `RETURN`)는 그대로(`DialogueService.triggerOf`). 서비스 19에서 `GREETING`은 나오지 않는다(16 응답의 인사 표정과 실험실만 씀). `intensity`는 `AWAY`에만(없으면 1, 1~`away-intensity-max` 3, 넘으면 400). 강도 2·3은 상황 칸 `AWAY_2`·`AWAY_3`.
- 친밀도 단계(`RelationQuery.stage`, 1~5)를 읽는다: 미리 쓴 대사 묶음을 고르는 데 쓴다. 장면 · 말투는 이 연결에 고정한 에피소드(`EpisodeService.forConnection`, 말투는 그 장면의 `tone`).
- AI 대사: `reaction-llm-triggers` = `GREETING`, `AWAY`, `RETURN`, `IDLE`이고 메이트 설정이 있는 캐릭터만(`ReactionWriter.usesLlm`). `ReactionWriter.generate`를 마감(7초) 안에(`LlmPurpose.REACTION`).
  - 답장과 같은 고정 블록(`mate.system` + `MateScene.systemVars`, 캐시를 같이 씀) + 최근 `reaction-context-lines`(6)줄(앞 반응 대사 · 16 첫마디 포함) + 사용자 차례 [반응 카드(`ReactionWriter.card`: 상대 이름, 지난 만남, "(방금 일어난 일)"이 무엇인지 한 줄, 정책의 사실 줄(`PolicyService.reactionPlan`: IDLE이면 답 안 받은 질문 "…아직 아무 말이 없다" · "지금 네 쪽: <장면 소재>", ADR 0057)) + `(방금 일어난 일: …)`]. "이번 말: …" 지시 줄과 `idleTalk`은 v10에서 뺐다. 반응 카드의 말투 예시 · 말버릇 · 길이 지시는 없다(ADR 0047 · 0053). 답장과 같은 구조화 출력(`MateScene.schema(c, true)`: 반응은 지문 칸이 늘 열림, ADR 0050 · 0053), 표정은 답장과 같은 규칙(`MateScene.expression`: 없거나 목록 밖이면 null). JSON이 아니거나 대사가 비면 예외 → 미리 쓴 대사.
  - 반응 대사(LLM이든 미리 쓴 대사든)는 `chat_messages`에 `reaction` = trigger로 남긴다(`DialogueService.saveReaction`): 다음 답장 · 반응 · 흐름 카드가 메이트가 방금 한 말을 안다. 32 대화방 기록에는 안 나간다(ADR 0047).
- 미리 쓴 대사: 에피소드 설정이 없는 캐릭터(`fallback: false`), LLM이 마감을 넘기거나 실패한 경우(`fallback: true`). `CharacterContents.next`(그 상황·단계 대사를 연결 단위로 순서대로) → 없으면 `FixedLines.reaction`(공통 `fixed.lines.yml`). 이때 감정은 비우고(`fallback: true`) 동작도 없다(TODO J-12).
- 음성: 요청 `tts` + 설정 `voiceEnabled` + 20 크레딧이면 대사 mp3를 같이 준다(ADR 0034, 2026-11-25).
- 감정 → 모션·표정은 20과 같은 `emotionReaction`.

**21 heartbeat (`SessionService.heartbeat`)**: 프론트의 시간 4개(`ConnectionTimes`: 연결 · 함께한(카메라 켬 + 얼굴) · 카메라 켠 · PIP, 0 ≤ present ≤ cameraOn ≤ connected, pip ≤ connected)를 저장한다. 값이 틀려도 생존 시각은 갱신하고 400을 준다. 응답: 청소년 남은 시간, 서버 시각, `stageUp`(지금 정산하면 단계가 오르는지 `RelationQuery.previewStage`로 미리 봄, 열릴 해금 콘텐츠).

### 22 연결 끊기

```mermaid
sequenceDiagram
  participant SS as SessionService.end
  participant D as DialogueService (SessionClosingAdapter)
  participant Rel as RelationCommands
  participant U as user.api
  SS->>SS: tx1 짧게: 연결 읽기, 시간 4개 검증 (잠금 없음)
  SS->>D: draft (트랜잭션 밖, DB 쓰기 없음)
  D->>D: recap (SUMMARY, 7초) ∥ 마무리 한마디 (미리 쓴 대사, LLM 없음)
  SS->>SS: tx2: 연결 잠금, 다시 검증, close (자리 비움 · 복귀 수)
  SS->>Rel: settleIntimacy (그날 인정 시간 · 단계)
  SS->>Rel: recordUnlocks (단계가 올랐으면)
  SS->>U: NotificationCommands.stageUp (단계가 올랐으면)
  SS->>D: close(draft): 카드 저장, 오래된 카드 정리, 메시지에 recapped_at
  D-->>SS: 마무리 한마디 → connections.closing_line
  SS->>U: ReferralRewards.qualify (첫 연결이면 초대 보상)
```

1. `SessionService.end`: `endType`은 `NORMAL`(기본) · `AUTO_AWAY`(10분 자리 비움, 판단은 프론트) · `MINOR_LIMIT`(청소년 3시간) · `CANCELLED`(전화 받기 연출 중 취소: 끝난 것으로만 저장하고 친밀도 정산 · 해금 · 알림 · 마무리 한마디 · 초대 보상 없음)만 받는다. 짧은 트랜잭션으로 연결을 읽고 시간 4개를 검증한다. 틀린 요청에는 LLM을 부르지 않는다.
2. `SessionClosingHandler.draft` → `DialogueService.draft` (트랜잭션 밖, 개발 서버 DB 풀 2개를 잡지 않으려고):
   - 아직 카드에 안 들어간 메시지(`recapped_at` 없음, 앞선 끊기에서 카드 쓰기에 실패한 것 포함)를 연결별로 나눠, 사용자가 말한 연결의 줄만 `ClosingWriter.recap`으로 카드 한 장으로. 머리말은 코드가 붙인다(`11/03 52분, …`), 본문 150자로 자름. 아는 사실은 되풀이하지 않게 같이 넣는다. 넣을 줄이 없으면 카드를 쓰지 않는다.
   - 사용자 말이 없는 연결(말 걸기 · 첫마디만, 취소한 연결 포함)의 줄은 카드에 넣지 않고 `ClosingDraft.silentIds`로 둔다(#340 · #342): 4에서 카드가 없어도 표시한다. 안 하면 다음 연결 카드에 섞여 인사를 두 번 한 것처럼 보였다. 취소(`CANCELLED`)는 이 단계를 건너뛰므로 그 연결의 첫마디 줄은 다음 종료 때 여기서 걸러진다.
   - 마무리 한마디: 캐릭터 설정에 `CLOSING` 대사가 있으면 그것(사용자 단위로 순서대로), 없으면 `fallbacks.closing`. LLM으로 쓰지 않는다(`closing.system`은 2026-11-30에 지움, ADR 0051).
   - 카드는 마감(7초) 안. 실패하면 카드 없음.
3. 두 번째 트랜잭션 `endLocked`: 연결을 잠그고, 이미 끝났으면 그 연결 기록을 돌려준다. 아니면 `close`:
   - 자리 비움은 이벤트로 센다(`AwayTime.awaySeconds`: AWAY부터 다음 PRESENT · RETURN까지, 카메라 켠 시간 − 함께한 시간을 넘지 않게).
   - `RelationCommands.settleIntimacy`(아래 친밀도 표). 단계가 오르면 `UnlockQuery.between`으로 열린 콘텐츠를 `recordUnlocks`, `NotificationCommands.stageUp`으로 알림(같은 트랜잭션).
   - `SessionClosingHandler.close` → 마무리 한마디를 `connections.closing_line`에.
   - `ReferralRewards.qualify`: 초대 코드를 입력한 뒤 처음 끝나는 연결이면 초대한 사람 · 받은 사람에게 1,000(크레딧 잠금이라 맨 끝).
4. `DialogueService.close`: 카드가 있으면 `conversation_recaps`에 저장, `recap-max`(2)장 넘는 오래된 카드 삭제, 카드에 넣은 메시지에 `recapped_at`(지우지 않음, 32 대화방 기록). 말 없는 연결의 줄(`silentIds`)은 카드가 없어도 `recapped_at`. 카드를 못 쓴 사용자 대화는 표시하지 않아 다음 끊기 때 같이 넣는다.
5. 연결 기록(`ReportResponse`, 22 · 23): 시간들(연결 · 함께한 · 자리 비움 · 카메라 켠), 대화 수, 복귀 수, 메이트, 친밀도(전후 단계 · 인정 시간 · 다음 단계까지 · `stageProgress` · 이번에 열린 것), 마무리 한마디, 초대 보상, 베타 피드백 가능 여부.
6. 자동 마감(`autoCloseStale`, 10분마다, heartbeat가 6시간 없으면)도 같은 두 단계로 `AUTO_CLOSED` 처리한다. 마지막 heartbeat 값으로 정산한다.

답장과 끊기가 겹칠 때: 답장 저장은 연결 행(`countReply`)을 먼저 잠그고, 끊기도 연결 행을 먼저 잠근다. 늦은 쪽이 기다렸다가 연결 상태를 보고 판단한다(잠금 순서 연결 → relation → 대화 → credit).

### 친밀도 (relation, PRD 8장 추천값, 확정 필요)

| 규칙 | 값 | 코드 |
|---|---|---|
| 하루 | 0시(KST)에 바뀜 | `common/time/KstDay` (모든 모듈이 같이 씀) |
| 인정 시간 | 이번 연결의 함께한 시간(카메라 켬 + 얼굴), 그날 남은 한도까지 | `IntimacyPolicy.credit` |
| 하루 한도 | 2시간(7200초, DB CHECK `relation_daily.credited_seconds`와 같음) | `DAILY_CAP_SECONDS` |
| 대화 없는 날 | 그날 대화 턴이 0이면 인정 절반 | `relation_daily.chat_turns`, `applyChatScore`가 셈 |
| 단계 | 누적 인정 0 / 1h / 5h / 15h / 40h → 1~5단계. 내려가지 않음. 단계 이름은 메이트 `stage_names` | `IntimacyPolicy.stageOf`, `STAGE_STARTS` |
| 진행률 | 지금 단계 안에서 0~100 (5단계면 100) | `IntimacyPolicy.stageProgress` |
| 해금 | 단계가 오르면 그 사이 `unlock_stage`의 콘텐츠(표정 · 보이스 대사)를 `user_unlocked_contents`에 | `recordUnlocks`, `UnlockQuery.between` |
| 정산 | 연결당 한 번(`relation_settlements`), 함께한 · 연결 시간 누적도 같이 | `RelationService.settleIntimacy` |

숫자는 운영 설정이 아니라 상수다(`IntimacyPolicy`). PRD의 '그날의 분위기'는 `connections.mood` 칸만 있고 코드는 없다.

### 호감도 (relation, 베타 화면에는 없음)

베타 화면은 친밀도만 쓰지만 호감도 코드는 relation에 남아 있다. 남은 곳은 20 · 28 응답 `affinity`와 `relation_logs`뿐이다. 대화 · 반응의 말투는 친밀도 단계를 쓴다. 대화 점수는 매기지 않는다: dialogue가 `applyChatScore`를 늘 0점으로 불러 그날 대화 턴만 센다(말의 종류 · 점수표 코드는 2026-11-30에 지움, ADR 0051).

| 규칙 | 값 | 코드 |
|---|---|---|
| 범위·시작 | 0~100, 처음 만나면 50 (`meet`, 연결 시작 때) | `RelationTypes.START_POINTS`, DB CHECK |
| 대화 점수 | 늘 0 (relation의 `chatDelta`는 점수가 오면 받을 수 있게 남아 있음) | `AffinityPolicy.chatDelta` |
| 대화 한 번 최대 오름 | +5 (상수, DB CHECK와 같음) | `AffinityPolicy.CHAT_MAX_GAIN` |
| 대화 하루 오름 상한 | +25 (내려가는 쪽은 상한 없음) | `chat-daily-gain-cap` |
| 심한 말 뒤 | 그날 오름 0 (`last_severe_at`) | `RelationService.applyChatScore` |
| 호감도 단계(20 · 28 `affinity.stage` 표시용) | 호감도 구간 0 / 30 / 70 / 90 → 1~4단계 | `capsule.relation.stages`, `AffinityPolicy.stageOf` |

자리 비움 감점 · 연속 출석은 2026-11-29에 코드 · 설정에서 지웠다(베타 이벤트로는 한 번도 돌지 않았다). 모든 변화는 `relation_logs`에 남고 같은 `requestId`는 한 번만 반영한다.

### 크레딧 (credit, ADR 0031)

| 규칙 | 값 | 코드 |
|---|---|---|
| 출석 | 홈 버튼(53)을 누르면 1,500 지급(하루 한 번(0시 기준), 409 `ALREADY_CHECKED_IN`), 받은 다음 날 오전 5시에 남은 출석분 소멸. 0시 ~ 오전 5시에는 어제 · 오늘 출석분이 같이 있고 먼저 사라지는 것부터 씀. 출석한 날이 14일이면 더 주지 않음(409 `ATTENDANCE_COMPLETED`, 빠진 날이 있어도 누적). 지급하면 `AttendanceGrantedEvent` → 알림 | `CreditService.ATTENDANCE_AMOUNT` · `ATTENDANCE_DAYS` · `checkIn`, `attendanceExpiry` |
| 초대 | 초대한 사람 · 받은 사람 1,000(쌓임). 받은 사람의 첫 연결이 끝날 때, 초대한 사람 몫은 최대 10명, 코드 입력은 가입 7일 안 | `ReferralService.REWARD` · `MAX_INVITER_REWARDS` · `INPUT_WINDOW`, `CreditCommands.grantInvite` |
| 차감 | 기본 0 / 보이스 20 / 고급 30 / 둘 다 50. 출석분 먼저, 그다음 초대분. 같은 `requestId`는 한 번 | `DialogueService.VOICE_COST` · `ADVANCED_COST`, `CreditCommands.spend` |
| 부족 · 소진 | `low`(100 미만), `exhausted`(0). 0이면 보이스 · 고급만 멈추고 기본 채팅 · 연결은 계속 | `CreditService.LOW_BELOW`, `Credits` |
| 처리 순서 | 사용자마다 advisory lock → 지난 출석분 소멸 → 조회 · 차감 · 지급 (배치 없음). 연타 · 두 탭의 출석도 이 줄에서 한 번만 | `CreditService` |

### 안전 (dialogue, J-17)

| 규칙 | 값 | 코드 |
|---|---|---|
| 판정 | 사용자 말만, LLM 전에. 기본 판정은 아무것도 잡지 않음(탐지 기준 확정 전). 답변 쪽 검사는 없음 | `SafetyChecker`, `PassingSafetyChecker` |
| 위반 턴 | LLM 없이 거절 대사, `safety` 경고 표시, 크레딧 안 깎음 | `SafetyGuard.refusalLine`, `MessageResponse.SAFETY_WARNING` |
| 정지 | `window`(24시간) 안에 `strike-limit`(3)번이면 마지막 위반부터 `suspension`(24시간) 동안 20 · 28이 403 `CHAT_SUSPENDED` (임시값) | `SafetyGuard.suspendedUntil`, `safety_strikes` |
| 초기화 | 47은 사용자 버튼으로만 있다. 제재 단계로 쓸지는 J-19 | `ChatRoomService.reset` |

47 대화 초기화는 메시지를 가리고(지우지 않음) 지난 카드와 아는 사실을 지운다. 친밀도 · 호감도 · 해금 · 크레딧 · 안전 정지는 그대로다(PRD는 친밀도 · 해금까지 지운다고 적음, 확정 필요). 그 메이트와 연결 중이어도 된다(12/2부터): 그 연결의 대화 상태를 비우고(`PolicyService.resetConversation`, 장면 · 하던 일 · 호감도 되풀이 상한은 남김), 초기화 전에 읽은 상태로 뒤늦게 저장하는 답장 · 반응은 덮어쓰지 않으며(`resets`), 끊기 초안이 쓴 카드도 그 줄이 가려졌으면 버린다.

### 기억 (dialogue)

세 겹이고 모두 크기가 정해져 있다(ADR 0022 결정 14·16).

| 겹 | 저장 | 크기 | 답장에 넣는 법 |
|---|---|---|---|
| ① 아는 사실 · 기억 | `character_memories` | 최대 `memory-max` 20개, 한 줄 1~80자 | `MateScene`이 종류(PROFILE · EVENT · THREAD) · 키워드로 고름 (결정 모델로 하나 고르던 `FactPicker`는 2026-11-30에 지움) |
| ② 지난 연결 흐름 | `conversation_recaps` | 최근 `recap-max` 2장 | 상황 카드에 다 넣음 |
| ③ 대화 원문 | `chat_messages` | 최근 `max(MateScene.HISTORY 30, history-lines)`줄 | LLM 메시지로 |

`MemoryKeeper.afterTurn` (답장 저장 뒤, 기본 비동기. 마감 20초 · 동시 8개 · 같은 사용자는 차례로(ADR 0047), 실패하거나 자리가 없으면 이번 턴은 기억 안 함):
1. 빈 말이나 전화번호·주민번호·계좌처럼 긴 숫자가 있으면 건너뛴다.
2. 결정 모델에게 [NOOP / ADD / UPDATE_{id} / DELETE_{id}] 중 하나를 묻는다. 앞 대화 `signal-context-lines`(4)줄을 맥락으로.
3. DELETE면 지우고 끝. ADD·UPDATE면 `LlmPurpose.MEMORY`로 40자 이내 한 줄을 쓰게 한다(80자에서 자름).
4. 새로 더해서 20개를 넘으면 결정 모델이 가장 덜 중요한 하나를 고르고, 못 고르면 PROFILE이 아닌 것 중 importance가 가장 낮은 것(같으면 오래된 것)을 버린다(ADR 0047. 전엔 가장 오래된 것 = 첫날의 이름 · 하는 일).
   - 고치기 · 지우기는 확신도가 `signal-min-confidence`(0.6) 이상일 때만. 키워드 없이 저장된 기억은 내용의 낱말로 떠오른다. 기억의 날짜("11/30")엔 카드에 넣을 때 오늘과의 거리를 붙인다(ADR 0047).

턴당 비용: 결정 1번 + 한 줄 쓰기 0~1번. `memory-enabled: false`면 이 단계가 통째로 빠진다.
회원 탈퇴 때는 `WithdrawalCleaner`가 대화(원문·카드 CASCADE)와 아는 사실을 지운다.

### 비용 (2026-11-05 로컬 실측, OpenAI)

옛 구조 · 옛 공급자의 값이다. 공급자를 Anthropic(답장 · 반응 Sonnet, 카드 · 기억 · 결정 Haiku)으로 바꾼 뒤의 전체 실측과 음성(TTS)은 다시 재지 않았다. 지금 남은 실측은 2026-11-28 Sonnet 답장 한 턴 중앙값 2.4초 · $0.0034(ADR 0037, 구조화 출력 전)뿐이다. `llm_usages`로 다시 셀 수 있다. 턴당 호출 수 · 가격표 · 고정 블록 길이는 `docs/pipeline/README.md` 9절.

| 호출 | 1회 |
|---|---|
| 채팅 답장 (gpt-5, 캐시 적중) | 약 $0.0016, 대화방 첫 턴은 $0.0045 |
| 상태 반응 (gpt-5-mini) | 약 $0.0002 |
| 연결 카드 (gpt-5-mini) | 약 $0.0003 |
| 결정 (Jev) | 가격 설정 없음 (`llm_usages`에 $0) |

연결 하나(채팅 20번)에 약 $0.037. 채팅 답장이 비용의 90% 이상이었다.

---

## 4. 설정값 표 (`application.yml`)

아래는 yml 기본값이다. `capsule.relation.*` · `capsule.dialogue.*` · `capsule.llm.*`의 대부분은 실험실 '운영 설정' 탭에서 배포 없이 바꿀 수 있고, 바꾼 칸이 이긴다(ADR 0026).
못 바꾸는 칸: API 키 · 공급자 주소 · 버전 헤더, `http-timeout` · `connect-timeout`, `log-content`, `lab.*`, `content-cache-ttl` · `content-max-cursors`, `away-intensity-max`(명세 19 요청 검사). yml에 없는 `capsule.tts.*` · `capsule.llm.advanced-model` · `capsule.dialogue.safety.*`도 운영 설정이 아니다(환경변수 · 시작할 때).

| 키 | 값 | 뜻 |
|---|---|---|
| `capsule.llm.provider` | `${CAPSULE_LLM_PROVIDER:fake}` | 기본 공급자: fake · anthropic · openai |
| `capsule.llm.fallback-provider` | 비움 | 기본 공급자 실패 때 한 번 더 |
| `capsule.llm.routes.DECIDE.provider` | `${CAPSULE_LLM_DECIDE_PROVIDER:}` | `jev`면 결정만 Jev, 실패하면 기본 공급자 |
| `capsule.llm.advanced-model` | (yml에 없음, 비움) | 고급 모드 채팅 모델. 비우면 기본 모델 (J-16) |
| `capsule.llm.http-timeout` / `connect-timeout` | 30s / 5s | 공급자 HTTP 한 번의 한도 |
| `capsule.llm.max-retries` / `retry-backoff` | 1 / 300ms | 429·5xx·연결 오류만 재시도 |
| `capsule.llm.log-content` | false (local true) | 서비스 호출 원문을 `llm_usages`에 남길지 |
| `capsule.llm.anthropic.thinking` | haiku: disabled, sonnet: between_tools (effort low) | Claude 5.5가 숨은 생각 토큰으로 빈 답을 내지 않게 (#92) |
| `capsule.llm.openai.reasoning-effort` | minimal | 추론 토큰 최소 |
| `capsule.llm.lab.enabled` | false (local true) | 실험실 `/internal/llm-lab` |
| `capsule.llm.lab.token` / `eval-parallelism` | `${CAPSULE_LLM_LAB_TOKEN:}` / 3 | 실험실 고정 토큰(`X-Lab-Token`) / 평가를 동시에 몇 개 돌릴지 |
| `capsule.llm.langfuse.host` / `public-key` / `secret-key` / `app` / `environment` | (yml에 없음) cloud.langfuse.com / 비움 / 비움 / false / local | Langfuse 기록 (ADR 0038). 키가 없으면 끔, 서비스 호출은 `app=true`일 때만 |
| `capsule.tts.provider` | (공용 yml에 없음) fake, 환경변수 `CAPSULE_TTS_PROVIDER`. prod 프로필은 기본값 없이 필수(빠지면 시작 실패, 무음 fake가 운영에 나가지 않게) | 기본 음성 공급자 fake · openai · elevenlabs (모델이 빈 메이트가 씀. 메이트는 `tts_model`로 공급자를 고름, ADR 0046) |
| `capsule.tts.model` / `voice` / `wait-after-done` | gpt-4o-mini-tts / coral / 30s | 메이트 목소리가 비었을 때 기본값, `done` 뒤 남은 음성 기다림 |
| `capsule.dialogue.reaction-llm-triggers` | GREETING, AWAY, RETURN, IDLE | 19에서 LLM으로 만들 trigger |
| `signal-min-confidence` | 0.6 | 결정 모델(기억 정리의 고치기 · 지우기) 확신도 기준 |
| `memory-max` / `recap-max` | 20 / 2 | 기억 크기 |
| `memory-async` / `memory-enabled` | true / true | 기억 정리를 따로 / 아예 끄기 |
| `llm-budget` | 7s | 명세 19·20·22: 이 안에 못 만들면 대체 대사 (28은 첫 대사 기준) |
| `in-flight-wait` / `in-flight-poll` | 35s / 200ms | 같은 requestId 처리 중일 때 기다림 (스트리밍 최대 30초보다 길게, #301) |
| `message-limit` / `message-limit-window` | 30 / 1m | 사용자당 메시지 한도(20 · 28 합침), 넘으면 429 |
| `away-intensity-max` | 3 | 19 AWAY 강도 상한 |
| `history-lines` / `signal-context-lines` / `reaction-context-lines` | 15 / 4 / 6 | LLM에 넣는 대화 줄 수 (`signal-context-lines`는 기억 정리의 앞 대화 수, 이름은 옛것) |
| `content-cache-ttl` | 30s | DB 캐릭터 설정 메모리 캐시 |
| `content-max-cursors` | 10000 | 순서대로 돌려 쓰는 상황 대사의 다음 자리를 몇 개까지 들고 있을지 |
| `capsule.dialogue.safety.strike-limit` / `window` / `suspension` / `refusal-line` | (yml에 없음) 3 / PT24H / PT24H / "그런 얘기는 하지 않을래. 우리 다른 얘기 하자." | 안전 정지 · 거절 대사 (J-17 임시) |
| `capsule.relation.*` | 위 호감도 표 | 호감도 하루 상한, 자리 비움, 출석, 레벨, 단계 (친밀도 숫자는 상수 `IntimacyPolicy`) |
| `capsule.relation.level-seconds` | 3600 | 옛 레벨: 함께한 시간 60분당 1 (20 · 28 `affinity.level`에만, 화면에 없음) |
| `capsule.session.auto-close-after` / `auto-close-interval` | 6h / PT10M | 자동 마감 |
| `capsule.beta.max-users` | `${CAPSULE_BETA_MAX_USERS:100}` | 베타 정원: 탈퇴하지 않은 가입자가 이 수 이상이면 가입 403 `BETA_FULL` |

`DialogueController.STREAM_TIMEOUT`(90초)은 설정이 아니라 상수다. 크레딧 금액(`CreditService` · `DialogueService` · `ReferralService`)과 청소년 3시간(`SessionService.MINOR_DAILY_SECONDS`)도 상수다.

---

## 5. 어디를 고치면 되나

| 바꾸고 싶은 것 | 파일 |
|---|---|
| 메이트 페르소나 · 에피소드(장면 · 말투 · 로어북) · 소재 | `characters/<code>/profile.yml` (`bible`, `episodes`, `rules`) · `topics.yml` → `profile.yml`의 `version` 올리기. 지금은 `chaerin` · `dohyun`. 로컬에서 바로 보려면 실험실 캐릭터 설정. 실험실에서 고친 적이 있는 DB에는 실험실 [파일 값으로 바꾸기]를 눌러야 들어감 |
| 대화 예시(메이트당 6쌍, 상대 얘기를 받는 법) | `quality.yml`의 `examples` (DB `character_profiles.samples`, ADR 0055). v10부터 프롬프트에 넣지 않고 품질 테스트의 베낌 측정에만 쓴다(ADR 0057) |
| 상황별 미리 쓴 대사(첫마디, 자리 비움, 말 걸기, 대체, 완료) | `lines.yml` |
| 로어북 카드 | `profile.yml`의 `lore`(공통) · `episodes[].lore`(그 장면만). 한 턴 최대 `MateScene.LORE`장 |
| 표정 이름 | `profile.yml`의 `expressions`(답 형식 · 스키마 enum에 이름만 들어감, `MateScene.format` · `schema`. `lines.yml` 대사에 목록 밖 이름이 있으면 불러오지 않음). 표정마다 "언제 쓰는지" 칸(`expressionGuide`)은 ADR 0053 뒤 안 읽어 파일에서 뺐다(ADR 0059) |
| 표정 → Live2D 모션 매핑 | `live2d_reaction_maps` (content, 예시 데이터는 `db/seed/R__demo_content.sql`) |
| 메이트 화면 칸 · 모델 · 이미지 · 목소리 | 관리용 API `/internal/content/**` (ADR 0033 · 0036). 세계관 · 내 역할 · 연령 등급 · 단계 이름은 등록 API에 없어 DB에 직접 |
| 메이트 배경 · 의상 목록 | 관리용 API `PUT /internal/content/mates/{mateId}/backgrounds` · `/outfits` (`character_backgrounds` · `character_outfits`) |
| 장면마다 배경 · 의상 · 화면 문구 · 도입 글 | `screen.yml`의 에피소드 code별 `background` · `outfit` (ADR 0041) · `place` · `summary` · `sampleLine` · `intro`. 연결 내내 고정, 대화 중에 바꾸지 않음 |
| 메이트 하나 (정체성 · 에피소드 · 로어북 · 소재 · 화면 문구 · 미리 쓴 대사 · 테스트) | `characters/<code>/` 폴더의 `profile.yml` · `topics.yml` · `screen.yml` · `lines.yml` · `quality.yml` (ADR 0059. 어느 파일이 바뀌어도 해시로 다시 들어간다. `profile.yml` 맨 위 `version`은 번호만, 내력은 `CHANGELOG.md`. 캐릭터 행은 `characterName`으로 찾는다) |
| 답장 · 반응 틀 | `prompts/mate.system.md` (둘 다, ADR 0047) |
| 연결 카드 프롬프트 | `prompts/summary.system.md` (마무리 한마디는 LLM이 아니라 `lines.yml`의 CLOSING) |
| 공통 고정 대사·대체 대사 | `prompts/fixed.lines.yml` |
| 상황 카드에 넣는 내용 | `MateScene.card`, 반응은 `ReactionWriter.card` |
| 기억할 가치 기준·한 줄 쓰기 지시 | `MemoryKeeper.keepQuestion`, `MemoryKeeper.WRITE_SYSTEM` |
| 친밀도 숫자(하루 한도 · 단계 시간) | `IntimacyPolicy` 상수 (DB CHECK `relation_daily`와 같이) |
| 크레딧 금액 | `CreditService.ATTENDANCE_AMOUNT` · `LOW_BELOW`, `DialogueService.VOICE_COST` · `ADVANCED_COST`, `ReferralService.REWARD` · `MAX_INVITER_REWARDS` |
| 안전 판정 · 정지 · 거절 대사 | `SafetyChecker` 구현(지금 `PassingSafetyChecker`), `capsule.dialogue.safety.*` |
| 호감도 숫자 | 바로: 실험실 '운영 설정'의 호감도. 기본값: `application.yml` `capsule.relation.*`. 공식은 `AffinityPolicy` |
| 메시지 속도 제한 | `capsule.dialogue.message-limit`·`message-limit-window` |
| LLM 마감(7초) | `capsule.dialogue.llm-budget` |
| 공급자 | 기본 · 대체 공급자는 환경변수만: `CAPSULE_LLM_PROVIDER` · `CAPSULE_LLM_FALLBACK_PROVIDER`(+ 키, 대체는 기본과 달라야 함, 키가 없으면 앱이 안 뜸, ADR 0044). 결정 모델은 `CAPSULE_LLM_DECIDE_PROVIDER`. 실험실 '운영 설정'은 용도별 모델 · 한도 · 용도별 공급자(routes)만 (용도별 공급자는 실험실이 덮을 수 있음). 시작 로그 "LLM 공급자: …"에 지금 값 |
| 고급 모드 모델 | `capsule.llm.advanced-model` (환경변수, J-16) |
| 음성 공급자 · 기본 목소리 | 환경변수 `CAPSULE_TTS_PROVIDER`, `TtsProperties` 기본값. 메이트별 목소리는 관리용 API |
| 용도별 모델 등급·토큰 한도 | `capsule.llm.routes` |
| 등급 → 실제 모델 이름 | `capsule.llm.anthropic.models`, `capsule.llm.openai.models` (Claude는 `thinking` 표도 같이) |
| 가격 | OpenAI 등은 `capsule.llm.prices`, Claude는 `Llm.DEFAULT_PRICES` |
| 새 LLM 용도 | `LlmPurpose` + `capsule.llm.routes` + `llm_usages` CHECK 넓히는 새 마이그레이션 |
| 스트리밍 대사 추출 | `ReplyStream.partial` |
| 베타 정원 | `CAPSULE_BETA_MAX_USERS` |

프롬프트 파일을 고쳐 배포하면 `PromptSeeder`가 그 본문을 새 ACTIVE 버전으로 넣는다. 실험실에서 켠 버전은 시드 파일이 그대로인 동안 유지된다.

---

## 6. 하네스 요약

자세한 것은 `docs/HARNESS.md`. 규칙은 프롬프트가 아니라 구조(훅·스크립트)로 지킨다(ADR 0005).

- 검증: `scripts/verify.sh --quick`(포맷 정리, 컴파일, `ModularityTests`, 바뀐 모듈 테스트) / `scripts/verify.sh`(PR 전: 머지된 마이그레이션 불변, zones 엄격 검사, 포맷 검사 포함). PR CI는 없다(ADR 0023). `.github/workflows`에는 공용 개발 DB 마이그레이션(`dev-db-migrate.yml`)만 있다.
- 마이그레이션: `scripts/new-migration.sh <모듈> <설명>`으로만 만든다. develop에 머지된 파일은 고치지 않는다.
- 로컬 실행: `scripts/run-local.sh`(worktree별 DB·포트), `--shared`(공용 개발 DB), `--reset`, `--info`. 끝까지 흐름 확인은 `scripts/smoke-flow.sh`.
- 구역·담당: `.harness/zones.conf`, 확인은 `python3 .harness/zones.py explain <경로>`.
- 훅(`.claude/hooks/`): `session_start.py`(지금 상황 알림), `zone_guard.py`(Edit/Write 구역 판정), `bash_guard.py`(마이그레이션 삭제·.env 읽기·develop/main push 차단). Stop 훅(멈추기 전 verify)은 없앰(ADR 0043).
- 스킬(`.claude/skills/`): `skeleton`, `verify`, `contract-change`, `spec-sync`, `pr-write`, `review-pr`. 에이전트: `reviewer`(PR 전 셀프 리뷰).
- 아직 판단이 안 된 자리는 코드의 `TODO(judgment)`와 `docs/specs/judgment-backlog.md`(J-01~J-20)에 모여 있다.
