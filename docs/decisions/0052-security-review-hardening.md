# 0052. 보안 리뷰 후속: 요청 제한의 접속 주소, 본문 상한, actuator, 로컬 포트

- 날짜: 2026-12-01
- 상태: 제안 (성욱, 승희 검토)
- 관련: ADR 0011(인증), 0018(Railway 개발 서버), 0027(실험실 로그인), api.md 공통 규칙 · 2 · 3 · 5 · 25

## 무엇
- 접속 주소: 요청 제한(로그인 · 메일 · 초대 코드 · 대기 명단 · 로그인 화면 메이트)은 모듈 코드가 X-Forwarded-For 맨 오른쪽(프록시가 붙인 값)에서 직접 읽는다. 헤더가 없으면 `getRemoteAddr()` (user `ClientAddress`, content `LoginMatesController`).
  - prod에는 `server.forward-headers-strategy`를 두지 않는다(지금 그대로). dev-server의 `framework`도 이 ADR에서는 바꾸지 않는다(아래 '남은 일').
- 요청 본문 상한: `/api/**` 64KB, 넘으면 413 `PAYLOAD_TOO_LARGE` (`common.web.RequestBodyLimitFilter`). 길이 없는(chunked) 본문은 읽으면서 센다. `/internal/**`(실험실 · 관리용)은 캐릭터 설정처럼 큰 본문을 받아서 뺀다.
- actuator: health 말고는 `denyAll`. 지금은 health만 웹에 노출돼 있지만, 노출을 늘리면 `anyRequest().authenticated()` 때문에 로그인한 사용자 누구나 볼 수 있었다.
- CORS 허용 주소에 `*`가 있으면 시작 실패. 쿠키(credentials)와 같이 못 써서 실행 중 모든 요청이 실패하는 것을 시작 때 알린다.
- docker-compose의 Postgres · Redis 포트를 127.0.0.1에만 연다. 비밀번호 없는 Redis와 capsule/capsule DB가 같은 네트워크의 다른 기기에서 보였다.

## 왜
- 보안 리뷰(2026-12-01)에서 나온 항목 중 공용 설정에 걸린 것.
- 접속 주소를 맨 오른쪽에서 읽는 이유: 앞쪽 값은 보내는 쪽이 꾸밀 수 있다. Railway 엣지는 X-Forwarded-For를 실제 접속 주소로 덮어쓴다고 한다(Railway 지원 답변)지만, 덮어쓰든 덧붙이든 맨 오른쪽은 엣지가 넣은 값이다.

## 버린 대안
- prod에도 `forward-headers-strategy: framework`(처음 안): Spring `ForwardedHeaderFilter`는 접속 주소를 `Forwarded: for=`, 없으면 X-Forwarded-For 맨 앞에서 읽는다. 엣지가 `Forwarded`를 지우지 않으면 보내는 쪽이 접속 주소를 정할 수 있어서(셀프 리뷰) 넣지 않았다. ADR 0027도 개발 서버에서 접속 주소를 꾸밀 수 있다고 보고 실험실을 토큰으로 막았다.
- `forward-headers-strategy: native`(Tomcat RemoteIpValve): 프록시 주소를 `internal-proxies`로 알아야 하는데 Railway가 프록시 주소 대역을 공개하지 않는다. 맞지 않으면 조용히 프록시 주소가 나오고, 맞으면 남은 앞쪽 값(보낸 쪽이 쓴 값)이 헤더에 남는다.
- 413 대신 400 INVALID_REQUEST: 명세 변경이 없지만 "JSON 형식이 틀림"과 섞여 원인을 알 수 없다.
- 리프레시 쿠키 엔드포인트(7 · 24)에 Origin 검사 추가: Spring Security CORS 필터가 이미 허용 목록 밖 Origin을 403으로 막고 있어서(테스트로 확인) 넣지 않았다. 대신 이 동작을 user 테스트로 고정했다.

## 남은 일
- 개발 서버(`framework`)에서 `Forwarded: for=…`를 바꿔 보낸 요청이 다른 주소로 세어지는지 확인. 꾸밀 수 있으면 dev-server의 `framework`를 없애고(https · 호스트 인식은 Swagger 등 쓰는 곳을 보고 따로) 실험실 로그인(`LabLoginController`)도 `ClientAddress` 방식으로.
- 프론트가 API를 프록시(Cloudflare Worker 등)를 거쳐 부르면 백엔드가 보는 접속 주소가 몇 개로 줄어 주소별 제한이 서비스 전체 한도가 된다. 브라우저가 백엔드를 직접 부르는지 확인(지금 CORS · `SameSite=None` 설정은 직접 부르는 모양).
- JSON 검증 방식 통일(`@Valid` + DTO 애너테이션)과 의존성 취약점 스캔 도구 도입은 이 ADR 범위 밖. 각각 따로 정한다.
