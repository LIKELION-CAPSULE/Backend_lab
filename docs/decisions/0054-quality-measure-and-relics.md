# 0054 품질 측정 바로잡기와 옛 응답 파서 · ChatPipeline · stageTones 삭제

- 날짜: 2026-12-01
- 상태: 확정 (승희)
- 관련: ADR 0048(버전 · 품질 스크립트) · 0050(구조화 출력) · 0051(옛 대화 경로 삭제) · ADR 0053(프롬프트 덜어내기)

## 배경

v5(ADR 0053) 측정을 독립 심사가 다시 보니 측정 쪽에 문제가 있었다. 사용자 원칙: 코드로 셀 수 있는 건 코드가 세고, 유물은 치운다.

- '끝맺음' 루브릭이 "매번 질문으로 끝나거나"를 보는데 질문 비율은 코드(`questionEnd`)가 이미 센다(이중 채점). 5턴 장면 대본은 사용자 말이 전부 질문이라 "너는?"으로 받는 게 자연스러운데 거기서 깎여, "묻지 말라" 문장을 프롬프트에 되살리고 싶게 만들었다(ADR 0053이 막은 방향).
- 심사 프롬프트의 "기준을 어긴 답이 하나라도 있으면 그 항목을 크게 깎는다": 5턴 대본의 지문 2개 중 하나가 삐끗하면 3~4점. ±1 흔들림(ADR 0048)의 주 원인.
- '흐름'은 먼저 건 말이 없으면 자동 10이라 평균이 부풀려졌다(v5 채린 13개 대본 중 8개가 자동 10).
- 합격 판정의 `total`은 심사 모델이 쓴 값인데 항목 평균보다 늘 낮고 감에 달렸다.
- 대본이 실제 흐름과 달랐다: 운영은 연결 시작(16)의 미리 쓴 첫마디가 기록에 남는데 대본은 사용자 말로 시작했다.
- ADR 0051이 "다음 PR"로 미룬 유물: `ChatPipeline`(구현 1개), 옛 `{"reply", "emotion"}` 답 파서, 세 줄 글(`표정: / 지문: / 말:`) 파서, `MateScene.spoken`의 괄호 떼기, `stageTones`(에피소드 tone이 늘 이겨 한 번도 안 쓰임), 반응 aside 조립 두 벌.

## 결정

### 측정 (`QualityService` · `EvalService` · `eval.judge.md` · `scripts/quality.sh`)

1. '끝맺음'은 "같은 틀 · 같은 끝맺음을 되풀이하지 않는가"만. 질문 비율 · 답 길이는 코드가 세니 채점하지 않는다고 적는다.
2. 심사 프롬프트: "어긴 답이 있으면 전체 답 중 어긴 답의 비율만큼 깎는다 (열 답 중 하나면 조금, 절반이면 크게)". 모델이 쓰던 `"total"`은 출력에서 뺐다(`EvalService.verdict`는 total이 없으면 항목 평균을 쓴다. 옛 답은 그대로 읽힌다).
3. '흐름'은 먼저 건 말(16 첫마디 · @트리거 반응)이 없는 대본에서 null(`QualityService.row`). 항목 평균 · 합격 평균에서 뺀다. 결과 json은 `"흐름": null`, `quality.sh`의 표는 "–".
4. 합격 판정의 `judge`는 코드가 센 항목 평균(null 제외, `MIN_JUDGE` 7.0은 이 값에). `Row.judge`는 더 이상 모델 값이 아니다. 실험실 평가 화면의 `judgeScore`도 2 때문에 항목 평균이 된다.
5. `scripts/quality.sh`에 `REPEATS`(기본 1): `REPEATS=3 scripts/quality.sh`. 표에 대본별 흐름 칸을 더했고, 심사 칸은 전엔 없는 키(`judgeScores.total`)를 읽어 늘 비어 있던 것을 `judge`로 고쳤다.
6. `EvalService.DEFAULT_RUBRIC`의 "길이: 3~6문장(명세 20)" 삭제(지운 설정의 잔재, ADR 0051). `JUDGE_MAX_TOKENS 1500`이 yml `max-tokens 600`을 덮는 건 그대로 두고 주석만(yml은 공용 PR).
7. `EvalService.play`가 대본 맨 앞에 16 첫마디를 넣는다: `EpisodeService.open`과 같은 단계(그 장면이 열리는 단계 묶음)의 미리 쓴 GREETING 대사(`CharacterContents.next`, 순번은 실행마다 처음부터)를 19 반응 행과 같은 꼴(`상황: 사용자와 영상통화가 막 연결됐다` + 표정)로 기록 · 대화록에 둔다. 대화록에는 "채린(연결 인사): …"로 나가고 심사 프롬프트가 그 이름표를 안다. 첫 답장이 "방금 인사했다"를 알고(`MateScene.narrate`도 운영과 같은 조건), 심사 '흐름'이 다시 인사하는지 본다. 운영은 ADR 0053의 `EpisodeService.saveGreeting`이 같은 꼴(상황 줄 + 표정 줄)로 `chat_messages`에 남긴다. 평가는 DB 연결 행이 없어 그 메서드를 부르지 않고 같은 꼴만 만든다.
   - 첫마디는 반응 턴(`@GREETING`)으로 세므로 `Row.reactions` · `turns` · 질문 비율에 들어간다(운영의 되묻기 힌트도 첫마디를 센다). 품질 대본은 전부 첫마디가 있어 흐름이 null이 되는 건 실험실에서 만든 케이스뿐이다.

### 유물 삭제

1. `ChatPipeline` 인터페이스 삭제. `SceneChatPipeline`이 `SCENE` 상수와 `reply(in, ctx)` 오버로드를 가진다. `DialogueService` · `LabService`는 이미 구현을 직접 받고 있었다.
2. `SceneChatPipeline.replyJson · replyText · spoken(Llm.Result) · length · JSON_KEY` 삭제. `{"reply", "emotion"}` 형식을 내는 곳이 없다(FakeProvider는 스키마가 오면 스키마대로 답한다).
3. `MateScene`의 세 줄 글 파서(`parse`의 글 갈래 · `partialSpoken` · `voiceLine`의 글 갈래 · `LABEL` 등 패턴 5개, 약 140줄) 삭제. 답장 · 반응 모두 스키마를 넘기고(ADR 0050) 세 공급자(Anthropic · OpenAI · Fake)가 다 스키마로 답하므로 글 갈래는 돌 일이 없다. `MateScene.reply`는 JSON만 읽고 아니면 예외(부르는 쪽이 대체 대사로). `parse`는 실험실에 붙여 넣은 글용으로 남기되 JSON 아니면 글 전체가 대사. `narration(String)`은 저장된 aside의 `지문:` 줄과 스트리밍 JSON만. `ReplyStream.partial`은 JSON의 `line` 칸만.
4. `MateScene.spoken`의 "(…)" 통째 떼기 삭제. 지문 칸이 따로 있는 구조화 출력 뒤엔 말 속 괄호가 지문일 확률이 낮아 "(진짜)" 같은 말이 지워졌다. 같은 이유로 `QualityService`가 말에 섞인 지문으로 세는 것도 `*…*`만.
5. `CharacterContent.stageTones` 삭제(코드 · 시더 · 리포지토리 · 서도현 profile.yml 블록. 채린 파일엔 원래 없었다). `toneFor(stage)` → `tone()`(지금 장면의 tone, 없으면 '보통'). `character_profiles.stage_tones` 컬럼은 두고 기본값 `'{}'`로 들어간다(공용 DB에 옛 서버가 도는 동안 같은 PR에서 지우지 않는다, ADR 0051과 같은 이유). 실험실 화면(`llm-lab/index.html`)의 '관계 단계별 사이' 칸은 빈 채로 보이고 저장하면 서버가 무시한다(모르는 칸은 버린다). 화면 정리는 실험실 PR에서.
6. 반응 aside 조립을 `MateScene.reactionAside(situation, emotion, narration)` 하나로. `EvalService`만 이걸 쓴다. **`DialogueService.saveReaction` · `EpisodeService.saveGreeting`은 후속**: 이 PR을 쓰는 동안 다른 PR(ADR 0053)이 그 자리를 고치고 있어 손대지 않았다. 같은 helper로 바꾸는 건 다음 정리 때(세 벌이 같은 꼴인 건 이 PR에서 맞춰 봤다).

### 두는 것과 이유

- `habits` · `scores` DTO 칸 · `character_habits` · `character_scores` 테이블: 마이그레이션이 필요하다. 점수 코드는 없지만 시더 · 리포지토리 · 실험실 편집기가 읽고 쓴다(ADR 0051과 같다). 테이블과 함께 다음 정리 때.
- `LlmPurpose.CLOSING`: `llm_usages.purpose` CHECK와 실험실에 저장된 운영 설정 `routes`가 이 값을 안다. 지우면 옛 행이 안 읽히고 저장된 설정 전체가 yml 값으로 돌아간다(ADR 0051).
- `expressionGuide` · `Voice.Tag.when`: 프롬프트에는 안 나가지만(ADR 0053) 실험실 캐릭터 편집기에서 사람이 보는 메모다.

## 버린 대안

- **심사가 '어긴 답 개수'를 주고 코드가 점수로 바꾸기**: 가장 코드다운 길이지만 심사 응답 스키마 · 저장 칸(`judge_scores`) · 실험실 화면이 다 바뀐다. 비율 문장 한 줄로 흔들림의 주 원인을 먼저 줄인다. 그래도 ±1이 남으면 그때.
- **흐름 항목을 반응 대본에만 넣기**(대본마다 루브릭을 달리): 루브릭이 대본마다 달라지면 항목 평균 표가 대본 묶음에 따라 흔들린다. 항목은 같고 값만 null이 낫다.
- **첫마디를 대본 턴(`@GREETING`)으로 profile.yml에 적기**: 대본 23개를 다 고쳐야 하고 빼먹으면 운영과 다른 흐름을 잰다. 코드가 늘 넣는다.
- **첫마디를 코드 셈(질문 비율 등)에서 빼기**: 운영의 되묻기 힌트가 첫마디를 세므로 재는 쪽도 같이 센다. 특별 취급이 하나 줄어든다.
- **`MateScene.reply`가 JSON이 아니면 글 전체를 대사로**(예외 대신): 잘린 JSON 조각이 말풍선에 나간다. 대체 대사가 낫다.

## 대가

- 측정 방식이 바뀌어 v5까지의 점수와 직접 비교할 수 없다. 이 PR에서 v5를 다시 재서 새 기준선으로 삼았다(`docs/pipeline/CHANGELOG.md` 'v5 (측정 0054)' 줄, 결과는 `docs/pipeline/quality/v5-m/`. 파이프라인은 그대로라 `v5/`를 덮지 않았다).
- 품질 대본의 턴 수 · 반응 수가 1씩 늘고(첫마디), 5턴 장면 대본의 질문 비율 분모가 6이 된다.
- 구조화 출력을 못 하는 공급자를 붙이면 답이 전부 대체 대사가 된다. 지금 세 공급자는 다 한다.

## 측정 (`QUALITY_DIR=v5-m scripts/quality.sh`, 2026-12-01, 흐름 · 지문 · 끝맺음 · 재미 · 형식)

| | v5 (옛 측정) | v5 (측정 0054) |
|---|---|---|
| 채린 | 8.3 · 5.9 · 5.4 · 6.4 · 9.1 | 8.4 · 6.4 · 5.9 · 6.9 · 10.0 (대본 심사 평균 7.9, 통과 10/13) |
| 서도현 | 9.2 · 5.8 · 5.7 · 5.6 · 8.6 | 8.5 · 6.0 · 6.2 · 5.9 · 9.5 (대본 심사 평균 7.6, 통과 11/13) |

- 형식 · 반응 · 일관성 · 대본 기준 · 장면이 0.7~2점 올랐다: 한 답의 삐끗이 항목 전체를 3~4점으로 끌어내리던 것(비율 감점으로 바꿈)이 사라진 몫으로 본다. 끝맺음은 0.5 오름(질문 이중 채점을 뺀 몫, 흔들림 범위 안).
- 흐름은 이제 모든 품질 대본에 첫마디가 있어 자동 10이 없다. 채린 8.3 → 8.4 · 서도현 9.2 → 8.5: 같은 숫자라도 이제는 실제로 이어 받았는지를 잰 값이다.
- 남은 실패는 5턴 장면 대본의 질문 끝 50%(코드 셈, 채린 2 · 서도현 2)와 Anthropic 응답 시간 초과 하나(채린 EP04 장면). 시간 초과는 첫 실행(두 메이트 동시)에서 셋, 메이트를 하나씩 돌린 두 번째에서 하나였다. 공급자 HTTP 읽기 한도 · 재시도는 이 PR 범위 밖.

## 되살리려면

이 PR 직전 커밋의 `git show`로 `ChatPipeline` · `MateScene.parse/partialSpoken` · `SceneChatPipeline.replyJson/spoken` · 서도현 `stageTones` 블록을 꺼낸다. 세 줄 글 형식의 근거는 ADR 0039 · 0045에 남아 있다.
