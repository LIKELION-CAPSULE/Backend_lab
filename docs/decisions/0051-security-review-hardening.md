# 0051. 보안 리뷰 후속: 요청 제한의 접속 주소, 본문 상한, actuator, 로컬 포트

- 날짜: 2026-12-01
- 상태: 제안 (성욱, 승희 검토)
- 관련: ADR 0011(인증), 0018(Railway 개발 서버), api.md 공통 규칙 · 2 · 3 · 5 · 25

## 무엇
- 접속 주소: 요청 제한(로그인 · 메일 · 초대 코드 · 대기 명단 · 로그인 화면 메이트 · 실험실 로그인)은 "프록시가 붙인 보낸 쪽 주소"로 센다.
  - prod도 dev-server처럼 `server.forward-headers-strategy: framework`. 없으면 `getRemoteAddr()`가 Railway 프록시 주소라 주소별 제한을 모든 사용자가 하나로 나눠 쓴다(초대 코드 조회 1분 30번이 전체 한도가 되던 문제).
  - 모듈 코드는 X-Forwarded-For 맨 오른쪽, 없으면 `getRemoteAddr()`(user `ClientAddress`, content `LoginMatesController`). framework는 헤더를 숨기고 `getRemoteAddr()`에 그 값을 넣으므로 두 설정 모두 같은 값이 나온다.
- 요청 본문 상한: `/api/**` 64KB, 넘으면 413 `PAYLOAD_TOO_LARGE` (`common.web.RequestBodyLimitFilter`). 길이 없는(chunked) 본문은 읽으면서 센다. `/internal/**`(실험실 · 관리용)은 캐릭터 설정처럼 큰 본문을 받아서 뺀다.
- actuator: health 말고는 `denyAll`. 지금은 health만 웹에 노출돼 있지만, 노출을 늘리면 `anyRequest().authenticated()` 때문에 로그인한 사용자 누구나 볼 수 있었다.
- CORS 허용 주소에 `*`가 있으면 시작 실패. 쿠키(credentials)와 같이 못 써서 실행 중 모든 요청이 실패하는 것을 시작 때 알린다.
- docker-compose의 Postgres · Redis 포트를 127.0.0.1에만 연다. 비밀번호 없는 Redis와 capsule/capsule DB가 같은 네트워크의 다른 기기에서 보였다.

## 왜
- 보안 리뷰(2026-12-01)에서 나온 항목 중 공용 설정에 걸린 것.
- Railway 엣지는 X-Forwarded-For를 실제 접속 주소로 덮어쓴다(Railway 지원 답변). 그래서 "맨 왼쪽(framework)"이든 "맨 오른쪽(모듈 코드)"이든 공개 경로에서는 같은 값이다. 단 `*.railway.internal`(같은 환경의 다른 서비스)로 오는 요청은 엣지를 거치지 않아 헤더를 꾸밀 수 있다. 지금은 앱 앞에 다른 내부 서비스가 없다.

## 버린 대안
- `forward-headers-strategy: native`(Tomcat RemoteIpValve): 프록시 주소를 `internal-proxies`로 알아야 하는데 Railway가 프록시 주소 대역을 공개하지 않는다. 맞지 않으면 조용히 프록시 주소가 나온다. dev-server가 이미 framework로 돌고 있어 같은 쪽으로 맞췄다.
- 413 대신 400 INVALID_REQUEST: 명세 변경이 없지만 "JSON 형식이 틀림"과 섞여 원인을 알 수 없다.
- 리프레시 쿠키 엔드포인트(7 · 24)에 Origin 검사 추가: Spring Security CORS 필터가 이미 허용 목록 밖 Origin을 403으로 막고 있어서(테스트로 확인) 넣지 않았다. 대신 이 동작을 user 테스트로 고정했다.

## 남은 일
- 개발 서버 배포 뒤 `X-Forwarded-For`를 바꿔 보낸 요청이 같은 주소로 세어지는지 한 번 확인.
- JSON 검증 방식 통일(`@Valid` + DTO 애너테이션)과 의존성 취약점 스캔 도구 도입은 이 ADR 범위 밖. 각각 따로 정한다.
