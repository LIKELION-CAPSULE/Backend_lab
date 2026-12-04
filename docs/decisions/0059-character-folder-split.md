# 0059. 캐릭터 설정 파일을 용도별 다섯으로 나눈다

- 날짜: 2026-12-04
- 상태: 확정 (승희)
- 관련: ADR 0040(메이트 템플릿 한 파일), 0047(해시로 다시 불러오기), 0053(프롬프트 덜어내기), #418(주석 정리)

## 무엇
`characters/<code>/profile.yml` 하나였던 메이트 설정을 같은 폴더의 파일 다섯으로 나눈다. 자바 쪽(`CharacterContent`, DB `character_profiles`, 실험실 API)은 그대로다. 바뀐 것은 `CharacterContentSeeder`가 폴더를 합쳐 읽는 것만.

| 파일 | 칸 | 어디로 가나 |
|---|---|---|
| `profile.yml` | version · characterName · speaker · safety · expressions · voice · bible · rules · lore · episodes(code · title · unlockStage · prompt · tone · lore) | 매 턴 프롬프트 + 로어북 |
| `topics.yml` | 에피소드 code → 소재 목록 | 할 말 없을 때 한 줄 |
| `screen.yml` | 에피소드 code → background · outfit · place · summary · sampleLine · intro | 화면(16 · 50) · 콘텐츠 code |
| `lines.yml` | GREETING · CLOSING · IDLE · AWAY · RETURN · REPLY_FALLBACK | 미리 쓴 대사 (LLM 안 거침) |
| `quality.yml` | examples + episodes · every · once | 품질 테스트 |
| `CHANGELOG.md` | 바꾼 내력 | 사람만 |

- 시더는 `profile.yml`을 기준으로 폴더를 찾고, 나머지 넷은 있으면 합친다(topics · screen은 에피소드 code로 맞춰 넣고, quality.yml의 examples는 최상위 examples로). 옛 한 파일 모양도 그대로 읽힌다.
- 해시(`content_hash`)는 다섯 파일을 정해진 순서로 이어 붙여 센다. 어느 파일을 고쳐도 다음 기동 때 다시 들어간다.
- `expressionGuide` 칸은 파일에서 뺀다. ADR 0053 뒤로 프롬프트에 들어가지 않아 읽는 코드가 없다(DB 열은 빈 맵으로 남고 다음 정리 때 지운다).

## 왜
- 채린 파일이 907줄 · 85,000자였는데 모델이 한 턴에 보는 글은 3,000자(4%)였다. 나머지는 화면 문구 · 콘텐츠 code · 고정 대사 · 테스트 대본 · 소재 95줄 × 5가 한 파일에 섞인 것이라 "프롬프트를 고치려면 어디를 보나"가 안 보였다(승희 2026-12-04: "뭘 이렇게 덕지덕지 붙여놓은거야", "분리좀 제대로 해줘").
- 고치는 사람이 다르다. 프롬프트(bible · rules · 장면)는 개발 · PM, 소재는 콘텐츠, 화면 문구는 프론트 · PM, 고정 대사는 녹음(closing-voices.yml)과 묶인다. 파일이 다르면 diff도 리뷰도 따로 간다.

## 버린 대안
- 한 파일 유지 + 주석만 정리(#418): 주석은 줄었지만 85,000자 중 프롬프트 4%는 그대로.
- 자바 `CharacterContent`까지 나누기(ProfileContent · ScreenContent …): DB · 실험실 · 콘텍스트 조립 전부 바뀐다. 파일을 읽는 자리만 바꾸면 같은 효과.
- 소재를 DB 표로: 지금은 파일이 원본(ADR 0047)이고 실험실이 파일 값으로 되돌릴 수 있어야 한다. 표로 가면 그 흐름이 깨진다.

## 대가
- 한 메이트가 파일 다섯. 어느 칸이 어느 파일인지는 각 파일 머리 주석과 이 표.
- 해시 입력이 바뀌어 머지 뒤 첫 기동 때 두 메이트가 같은 값으로 다시 들어간다(실험실 수정본은 실험실이 켜진 서버에서 그대로). quality.yml은 DB에 안 들어가지만 해시에는 들어가서, 대본만 고쳐도 같은 값으로 한 번 다시 들어간다.
- 실험실 캐릭터 설정 화면(`llm-lab/index.html`)은 아직 `expressionGuide` 칸을 보여 주고 저장한다. 저장하면 DB에 들어가고 reseed하면 비워진다. DB 열과 함께 다음 정리 때 지운다.
- 시더가 막는 것: topics.yml · screen.yml의 에피소드 code가 profile.yml에 없으면(오타) 그 메이트를 건너뛰고 로그. screen.yml이 profile.yml의 칸을 덮으려 해도 같다.
- mate-lab의 캡슐 엔진 재현은 자기 `character.yml`을 쓰고 이 파일을 읽지 않는다. 영향 없음.
