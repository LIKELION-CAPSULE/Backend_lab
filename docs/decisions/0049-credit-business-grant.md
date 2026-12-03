# 0049 운영 지급 크레딧 (BUSINESS)과 지급 기록 테이블

- 결정
  - 크레딧 종류에 **운영 지급분** `BUSINESS`를 더한다(`credit_grants.kind` · `credit_ledger.type`). 출석분 · 초대분처럼 잔액에 합쳐지고, 사라지지 않는다. 쓰는 순서는 출석분 먼저, 그다음 오래된 순(ADR 0031 그대로)
  - 지급 기록은 `credit_business_grants`(누구에게 · 얼마 · 왜(reason) · 누가(granted_by) · 어느 지급 건(grant_id))에 한 행씩 남긴다. 운영 DB가 Supabase라(ADR 0016) 대시보드 테이블 편집기에서 그대로 본다
  - 지급은 관리용 API `POST /internal/credit/business-grants` `{userId, amount, reason, grantedBy}` → 201, 지급 뒤 `Credits`. 토큰은 콘텐츠 관리용 API(ADR 0033)와 같은 `CAPSULE_CONTENT_ADMIN_TOKEN`. 없으면 API와 보안 체인이 생기지 않는다
  - 사용자에게는 내역(34) `type: BUSINESS`, 문구 "캡슐 지급"으로 보이고(확정 필요), reason은 운영 기록에만 둔다. 33 `Credits`에 `businessBalance`를 더한다(기존 생성자는 남김)
- 이유
  - 팀 QA · 체험단처럼 하루 1,500보다 많이 써야 하는 사람에게 넣어 줄 길이 없었다. 출석 · 초대만으로는 고급 모드 · 보이스를 길게 시험할 수 없다
  - 누가 왜 줬는지 남아야 베타 지표(크레딧 소진율 · 원가, PRD 9장)에서 운영 지급분을 빼고 볼 수 있다
- 버린 대안
  - Supabase에서 `credit_grants`에 직접 INSERT: 내역(`credit_ledger`)과 `balance_after`가 안 맞고, 사용자 잠금 없이 들어가 차감과 엇갈린다
  - 초대분(`INVITE`)으로 넣기: 화면에 "친구 초대"로 보이고, 초대 지표에 섞인다
  - 별도 토큰 `CAPSULE_CREDIT_ADMIN_TOKEN`: 운영 도구가 하나뿐이라 토큰을 늘리면 Railway 설정만 늘어난다. 나눠야 할 사람이 생기면 그때 분리
  - 사용자 확인을 user 모듈 `UserQuery`로: user가 이미 credit을 써서(초대 보상) 모듈 순환이 생긴다. 없는 사용자는 FK 위반으로 막고 404로 바꾼다
- 대가
  - 관리 토큰 하나로 콘텐츠 등록과 크레딧 지급을 모두 할 수 있다. 토큰이 새면 크레딧도 줄 수 있으니, 새면 환경변수를 바로 바꾼다
  - 탈퇴한 사용자에게도 줄 수 있다(행이 남아 있으므로). 운영자가 id를 확인하고 부른다
