# 메이트 대화 파이프라인 설명서: API부터 LLM · TTS까지

메이트 대화에서 API 호출 한 번이 서버 안에서 어떻게 흘러 화면 · 소리로 나가는지 적는다. 읽는 사람: PM · 프론트 개발자 · 새로 온 백엔드 개발자.

- 기준: feature/dialogue-policy-v10 (파이프라인 v10, ADR 0057). 2026-12-01.
- 코드 이름은 괄호 안에 `클래스.메서드`로 적는다. 숫자는 코드 · 설정 · ADR에서 확인한 것만 적는다. 확인하지 못한 것은 "확인 필요"로 적는다.
- 더 넓은 구조는 [`docs/ARCHITECTURE.md`](../ARCHITECTURE.md), API 필드는 [`docs/specs/api.md`](../specs/api.md), 결정의 이유는 [`docs/decisions/`](../decisions/), 버전별 점수는 [`CHANGELOG.md`](CHANGELOG.md)에 있다.
- 코드가 바뀌면 이 문서도 같이 고친다. 파이프라인 버전을 올리는 PR이면 4 · 8절을 본다.

---

## 1. 한 장 요약

사용자가 연결 화면에서 말을 보내면(28) 서버는 먼저 요청을 검사하고 사용자 말을 저장한다. 그다음 코드가 이번 턴의 행동을 정한다(정책, v10): 사용자 말의 신호가 뚜렷하면 코드가 바로, 아니면 결정 모델(Jev)에 객관식을 묻는다. 행동 이름은 모델에 가지 않는다. 대신 조건이 맞는 사실 줄("네가 물은 '…'에 상대는 답 대신 웃기만 했다" 등)이 상황 카드 끝에 붙는다. 그다음 코드가 프롬프트를 조립한다. 재료는 메이트 설정 파일(`profile.yml`, DB로 들어감), 이번 연결의 대화, 메이트가 아는 사실(기억), 지난 만남 카드, 사실 줄이다. 답장 LLM(Claude Sonnet)은 한 번 부른다. LLM은 칸이 정해진 JSON(표정 · 말투 · 소리 · 말 · 지문)으로 답한다. 서버는 그중 '말' 칸을 글자가 생기는 대로 화면에 흘려 보낸다. 음성이 켜져 있으면 말을 문장마다 잘라 TTS(ElevenLabs 또는 OpenAI)에 넘기고, 받은 mp3를 같은 스트림으로 보낸다. 답이 오면 코드가 후보를 검사한다(되묻기 · 겹침 · 존댓말이면 탈락. 28은 이미 나갔으니 기록만, 20은 한 번 더 받는다). 답이 끝나면 저장 · 크레딧 차감을 한 트랜잭션으로 한다. 그 뒤 대화 상태(`dialogue_states`)를 적고, 따로 기억을 정리한다. 7초 안에 LLM이 아무 글도 보내지 않으면 미리 쓴 대체 대사로 답한다(글이 오기 시작했으면 끝까지 기다림).

```mermaid
flowchart TD
  FE["프론트: 연결 화면"] -->|"28 POST messages/stream"| C["DialogueController.stream"]
  C --> A["DialogueService.accept<br/>검증 · 재전송 · 잔액 · 사용자 말 저장 · 속도 제한"]
  A --> V["DialogueService.withVoice<br/>이번 턴 음성을 켤지"]
  V --> R["DialogueService.answer<br/>대화 · 기억 · 지난 만남 · 장면 모으기"]
  R --> S{"안전 판정"}
  S -->|"위반"| REF["거절 대사 (LLM 없음)"]
  S -->|"통과"| POL["PolicyService.plan<br/>신호 → 행동 → 가드 → 사실 줄<br/>(흐릿하면 Decider: Jev → Haiku)"]
  POL --> P["SceneChatPipeline.reply"]
  P --> SYS["고정 블록<br/>mate.system.md + profile.yml"]
  P --> HIS["이번 연결 대화 최근 30줄<br/>캐시 지점 하나"]
  P --> CARD["상황 카드 (끝에 사실 줄) + 이번 말"]
  P --> SCH["답 스키마 (JSON 칸)"]
  SYS --> G["LlmGateway → AnthropicProvider<br/>Claude Sonnet, 스트리밍"]
  HIS --> G
  CARD --> G
  SCH --> G
  G -->|"지금까지의 JSON 글"| RS["ReplyStream: 문장마다 표정 · line 칸 꺼냄"]
  RS -->|"SSE reply"| FE
  RS --> TS["TtsSegmenter: 문장마다 자름<br/>SpeechText: 읽기용 정리"]
  TS --> TTS["RoutingTtsClient<br/>ElevenLabs · OpenAI · 가짜"]
  TTS -->|"SSE audio (mp3)"| FE
  G --> PARSE["MateScene.reply: JSON 칸 나누기"]
  PARSE --> CHK["DialoguePolicy.check · pick: 후보 a/b 검사<br/>28은 a가 통과한 뒤에만 흘림 · 20은 나은 쪽"]
  CHK --> SAVE["저장 트랜잭션<br/>대화 수 · 답장 · 크레딧"]
  REF --> SAVE
  SAVE -->|"SSE done"| FE
  SAVE --> ST["PolicyService.commit<br/>대화 상태 저장 (dialogue_states)"]
  SAVE -.->|"따로"| MEM["MemoryKeeper.afterTurn<br/>기억 정리"]
  FE --> PLAY["말풍선 · 지문 · 표정 · mp3 재생"]
```

한 턴에 서버가 부르는 외부 서비스:

| 무엇 | 몇 번 | 언제 |
|---|---|---|
| 정책 읽기 (결정 모델: Jev → 실패하면 Haiku) | 0~1 | 답장 앞. 신호(웃음 · 맞장구 · 피곤)가 뚜렷하지 않을 때만 |
| 답장 LLM (Sonnet) | 1 (20은 탈락이면 2) | 사용자 말마다 |
| 기억 정리 LLM (Haiku · 결정 모델) | 1~3 | 답장 뒤, 따로 |
| TTS | 문장 수만큼 | 28에서 음성이 켜졌을 때 |

---

## 2. 용어

| 용어 | 뜻 | 코드 · 데이터 |
|---|---|---|
| 연결 | 사용자가 메이트 한 명과 영상통화를 켠 한 번. 시작(16)부터 끊기(22)까지. 코드 · DB는 아직 '세션'이라는 이름을 쓴다 | `connections`, `SessionService`, 변수 `sessionId` |
| 대화방 | 사용자 × 메이트 하나. 연결이 바뀌어도 같은 방 | `conversations` |
| 에피소드(장면) | 메이트가 지금 어디서 무엇을 하는지. 메이트마다 5개, 친밀도 단계로 열린다. 연결 시작 때 하나로 정해 끝날 때까지 그대로. 배경 · 의상도 장면을 따른다 | `profile.yml`의 `episodes`, `EpisodeService.open` |
| 친밀도 단계 | 1~5. 함께한 시간으로 오른다. 열리는 장면과 미리 쓴 대사 묶음을 정한다 | `RelationQuery.stage` |
| 고정 블록 | 매 턴 똑같이 들어가는 시스템 프롬프트. 정체성 · 장면 · 장면 말투 · 규칙 · 답 형식. 같은 글이라 캐시된다 | `mate.system.md` + `MateScene.systemVars` |
| 대화 예시 | v6의 메이트당 6쌍(`# 말하는 예`). v10은 쓰지 않는다: 모델이 틀과 소품을 베꼈다. `examples`는 `quality.yml`로 옮겨 품질 테스트의 베낌 측정에만 쓴다(ADR 0059) | ADR 0055 → 0056 |
| 상황 카드 | 이번 턴에만 들어가는 사실 묶음. 사용자 말 바로 앞에 `<상황> … </상황>`으로 붙는다. 끝에 정책의 사실 줄 | `MateScene.card` |
| 대화 상태 | 연결마다 한 행. 화제 상태 · 메이트의 마지막 질문과 그 상태(답 기다림 · 답 받음 · 넘겨짐) · 그만 꺼낼 낱말 · 최근 행동 · 쓴 소재 · 상대 기분 · 상대가 꺼내 둔 얘기 · 턴 수. 모델에는 가지 않는다. 연결이 끝나면 지운다 | `dialogue_states`, `PolicyState`, `PolicyService` |
| 행동(move) | 이번 답에서 메이트가 할 것: follow(받아 넓힘) · ask · answer · tease · laugh_along · empathize · switch(화제 전환) · initiate(먼저 뭔가 함). 코드 또는 결정 모델이 정하고, 모델에는 안 간다. 어떤 사실 줄을 넣을지 · 후보 검사에만 쓴다 | `DialoguePolicy.MOVES` |
| 사실 줄 | 카드 끝의 한 줄짜리 사실. "네가 물은 '…'에 상대는 답 대신 웃기만 했다" · "방금 네가 먼저 말을 걸었다: '…'" · "상대가 아까 꺼낸 얘기: '…'" · "네 쪽 얘기: …" · "지금 네 쪽: …". 조건이 맞을 때만, 지시문("~해라")은 없다 | `DialoguePolicy.facts`, `ChatInput.Policy.facts` |
| 후보 검사 | 답이 온 뒤 코드가 매기는 탈락 · 벌점. 되묻기 · 3-gram 겹침 0.5 이상 · 존댓말은 탈락 | `DialoguePolicy.check` |
| 반응 | 사용자가 말하지 않았는데 메이트가 먼저 하는 말. 자리 비움 · 복귀 · 말 걸기(19)와 연결 첫마디(16). 대화에 저장되지만 대화방 목록(32)에는 안 나온다 | `chat_messages.reaction` |
| 지문 | 말풍선 위에 보이는 짧은 글. 메이트의 속마음 · 처한 상황. 눈에 보이는 동작 · 표정 · 옷 · 배경은 쓰지 않는다(화면이 보여 줌). 코드가 정한 턴에만, 많아야 세 답에 한 번 | 응답 `narration`, `MateScene.narrate` |
| 표정 | 메이트 Live2D 얼굴. 메이트마다 정해진 8개 중 LLM이 하나 고른다 | 답 칸 `expression` → 응답 `emotion` · `expression` |
| 목소리 태그 | 화면에 안 나오고 음성에만 붙는 말투 · 소리 표시. 예: `[curtly]`(퉁명), `[chuckles]`(피식). ElevenLabs v3 · v4 모델만 읽는다 | 답 칸 `voice` · `sound`, `profile.yml`의 `voice` |
| 소재 | 메이트 쪽에서 일어난 일 한 줄. 장면마다 90개 남짓. 정책이 화제 전환(switch) · 말 걸기(initiate)로 정한 턴에 안 쓴 것부터 하나를 사실 줄("네 쪽 얘기: …" · "지금 네 쪽: …")로 넣는다. "방금 있었던 일"이라 쓰면 옛 일 · 상대 말로 읽혔다(v10 채린 측정) | `episodes[].topics`, `DialoguePolicy.material` |
| 로어북 | 대화에 특정 낱말이 나오면 그때만 넣는 설정 카드. 한 턴 최대 3장 | `lore`, `episodes[].lore`, `CharacterContent.loreFor` |
| 기억 | 메이트가 사용자에 대해 아는 사실. 최대 20줄. 늘 아는 것(PROFILE) · 있었던 일(EVENT) · 하다 만 이야기(THREAD) | `character_memories`, `MemoryKeeper` |
| 지난 만남 카드 | 연결이 끝날 때 LLM이 쓰는 한두 문장 요약. 최근 2장만 남긴다 | `conversation_recaps`, `ClosingWriter.recap` |
| 숨긴 칸 | 답장의 표정 · 목소리 · 지문을 줄 글로 저장한 것. 다음 턴 프롬프트에 다시 들어간다 | `chat_messages.aside` |
| 캐시 | LLM 공급자가 같은 앞부분을 5분 동안 기억해 두는 것. 캐시에서 읽은 입력은 값이 1/10이다(Sonnet 입력 $2, 캐시 읽기 $0.20, 백만 토큰당) | `cache_control: ephemeral`, `Llm.DEFAULT_PRICES` |
| 구조화 출력 | LLM 답을 칸이 정해진 JSON으로 강제하는 것. 표정 · 말투 · 소리는 목록 밖 값을 쓸 수 없다 | `MateScene.schema`, ADR 0050 |
| 대체 대사 | LLM이 7초 안에 못 하거나 실패하면 쓰는 미리 쓴 말 | `lines.REPLY_FALLBACK`, `fixed.lines.yml` |
| 파이프라인 버전 | 답의 글을 바꾸는 코드 · 프롬프트가 바뀌면 올리는 번호. 지금 `v10` | `PipelineVersion.CURRENT` |

---

## 3. API별 흐름

LLM · TTS가 닿는 API만 적는다. 요청 · 응답 필드 전체는 [`docs/specs/api.md`](../specs/api.md)에 있다.

### 16. 연결 시작 `POST /api/connections`

**언제**: 메이트 상세에서 '연결하기'를 누를 때.

**서버가 하는 일** (`SessionService.start`)
1. 메이트 · 온보딩 · 진행 중 연결 · 청소년 하루 3시간을 검사한다.
2. 연결 행을 만든다. 처음 만나면 관계 행도 만든다(`RelationCommands.meet`).
3. 장면을 정해 이 연결에 고정한다(`EpisodeService.open` → `mate_connection_episodes`). 사용자가 51로 고른 장면이 열려 있으면 그것, 아니면 친밀도로 열린 장면 중 마지막이다(12/3부터 열린 장면은 언제든 고른다). 이 사용자가 이 장면으로 처음 연결하면(이 장면의 연결 행이 이번 하나) 장면의 도입 나레이션(`episodes[].intro`)을 16 `intro`로 준다. 프롬프트에는 안 들어간다.
4. 첫마디를 고른다. 그 장면이 열리는 단계의 미리 쓴 `GREETING` 대사 중 하나다(사용자마다 순서대로, `CharacterContents.next`).
5. 첫마디를 대화에 저장한다(`EpisodeService.saveGreeting`). 19 반응과 같은 꼴이다: `reaction=GREETING`, 숨긴 칸에 `상황: 상대와 영상통화가 막 연결됐다`와 표정 줄. 그래서 첫 답장이 "방금 인사했다"를 안다(ADR 0053). 첫마디가 질문이면 대화 상태에 '답 기다림'으로 적는다(`PolicyService.onGreeting`, v10).
6. 장면의 배경을 연결의 지금 배경으로 저장한다. 장면의 의상에 모델이 있으면 메이트 모델을 그 모델로 준다.

**LLM**: 부르지 않는다.

**저장**: `connections`, `mate_connection_episodes`, `chat_messages`(첫마디 한 줄).

**응답 중 대화 관련 칸**
```json
{
  "greeting": { "trigger": "GREETING", "intensity": null, "line": "…왔냐. 늦었잖아. 빨리 앉기나 해.", "expression": null, "audio": null },
  "episode": "EP01",
  "background": "classroom_sunset",
  "outfit": { "code": "school_uniform", "name": "…", "imageUrl": "…" }
}
```
- `greeting.expression`: 대사에 붙은 표정이 있으면 그것, 없으면 반응표의 GREETING 표정.

**TTS**: 없다. `greeting.audio`는 늘 null.

**실패하면**: 그 장면에 미리 쓴 첫마디가 없으면 `greeting.line`이 null이다.

### 17. 이어하기 `POST /api/connections/{id}/resume`

- 같은 `EpisodeService.open`을 다시 부른다. 장면은 이미 고정돼 있어 그대로다.
- 첫마디 행은 요청 id가 연결마다 고정(`greeting-<connectionId>`)이라 다시 저장되지 않는다. 미리 쓴 첫마디의 순번만 하나 넘어간다(코드 주석의 알려진 한계).
- LLM · TTS 없음. 응답에 `greeting`이 없다.

### 18. 상태 기록 `POST /api/connections/{id}/events` (참고)

- LLM 없음. `PRESENT` · `AWAY` · `RETURN` · `IDLE_TALK`를 저장하고 `eventId`를 준다. 대사는 이 `eventId`로 19를 불러 받는다.
- 말 걸기 타이머는 프론트에 있다: 설정 `talkFrequency`가 `SOMETIMES`면 3분, `OFTEN`이면 1분 동안 대화가 없을 때 `IDLE_TALK`.

### 19. 상태 반응 `POST /api/connections/{id}/events/{eventId}/reaction`

**언제**: 18에서 `AWAY` · `RETURN` · `IDLE_TALK`를 보낸 뒤. `AWAY`는 1분 · 5분 뒤 같은 `eventId`로 강도 2 · 3을 다시 부른다.

**서버가 하는 일** (`DialogueService.react`)
1. 연결 · 이벤트를 확인하고 trigger를 정한다(`IDLE_TALK` → `IDLE`). 강도는 `AWAY`에만, 1~3.
2. 친밀도 단계를 읽는다(장면 · 미리 쓴 대사 묶음을 고르는 데 쓴다).
3. LLM으로 쓸지 정한다(`ReactionWriter.usesLlm`): 운영 설정 `reaction-llm-triggers`(`GREETING` · `AWAY` · `RETURN` · `IDLE`)에 있고, 메이트 설정(에피소드)이 있을 때만.
4. 정책이 사실 줄을 준다(`PolicyService.reactionPlan`, v10). 말 걸기(`IDLE`)만: 답 안 받은 질문이 있으면 "네가 물은 '…'에 상대는 아직 아무 말이 없다"(그 질문은 '넘겨짐'으로), 장면 소재 중 안 쓴 것 하나 "지금 네 쪽: …", 상대가 꺼내 둔 얘기가 있으면 "상대가 아까 꺼낸 얘기: '…'". 다른 사건은 사실 줄이 없다.
5. LLM을 한 번 부른다. 7초 안에(`ReactionWriter.generate`).
6. 실패하거나 7초를 넘으면 미리 쓴 대사로 바꾼다(`fallback: true`, 표정 없음).
7. 반응 대사를 대화에 저장한다(`DialogueService.saveReaction`). 숨긴 칸 첫 줄은 그때 일어난 일(`상황: 상대가 1분째 돌아오지 않았다`)이다. 다음 답장 · 반응 · 지난 만남 카드가 메이트가 방금 한 말을 안다.
8. 대화 상태를 적는다(`PolicyService.commitReaction`): 나간 말이 질문이면 '답 기다림', 꺼낸 소재는 쓴 것으로. 다음 답장 카드에는 "방금 네가 먼저 말을 걸었다: '…'" 사실이 붙는다(`PolicyService.opened`: 직전 메이트 줄의 숨긴 칸이 `상황: `으로 시작할 때).
9. 표정 이름으로 Live2D 표정 · 모션을 찾는다(`ReactionQuery.pick`, `live2d_reaction_maps`).
10. `tts: true`면 음성을 만든다(아래).

**LLM**
- 용도 `REACTION`, 모델 등급 smart = `claude-sonnet-5-5`, 출력 한도 800 토큰. 답장과 같은 모델이다(#337: 고정 블록 캐시를 같이 쓰고 성격이 어긋나지 않게).
- 보내는 것: 고정 블록(답장과 같다) + 이번 연결 최근 6줄(`reaction-context-lines`, 16 첫마디 포함) + 마지막 사용자 차례(반응 카드 + 일어난 일).
- 답 스키마는 답장과 같다. 반응은 지문 칸이 늘 열린다.

반응 카드 예시 (`ReactionWriter.card(nickname, summary, facts)`):
```
<상황>
상대: 민준
<지난 만남들>
11/30 42분, …
"(방금 일어난 일)"은 네가 화면 너머로 본 일이다. 자리를 비운 일이면 상대는 아직 돌아오지 않았다.
</상황>

(방금 일어난 일: 상대가 1분째 돌아오지 않았다)
```
- 지시 줄("이번 말: 방금 일어난 일에 한마디" · 말 걸기의 "꺼낼 만한 얘기")은 v10에서 뺐다(ADR 0057). 말 걸기(`IDLE`)면 `</상황>` 앞에 위 4번의 사실 줄이 들어간다. 예: `네가 물은 '오늘 뭐 했어?'에 상대는 아직 아무 말이 없다.` / `지금 네 쪽: 창틀에 축구공이 또 맞았다. 오늘만 네 번째` ("지금 네 쪽: " + 소재 원문, `DialoguePolicy.idleFacts`).

**저장**: `chat_messages`(반응 한 줄, 같은 `requestId`면 처음 것), `llm_usages`, 음성이면 크레딧 내역.

**응답**
```json
{
  "requestId": "5b1f…",
  "characters": [{
    "characterId": 4, "content": "…어디 갔다 온 거야. 말도 없이.",
    "narration": "말도 없이 자리를 뜬 게 신경 쓰였다. 기다린 티는 내고 싶지 않다.", "emotion": "삐짐",
    "motion": null, "expression": { "name": "삐짐", "file": "…" }, "fallback": false, "audioBase64": null
  }],
  "charged": 0, "credits": null
}
```

**TTS**: `tts: true` + 설정 `voiceEnabled` + 크레딧 20 이상이면 대사 전체를 mp3 하나로 만든다(`VoiceStreams.speakOnce`). `audioBase64`에 base64로 담는다. 음성을 만들었을 때만 20을 깎는다.

**실패하면**

| 무엇이 | 결과 |
|---|---|
| LLM 실패 · 7초 넘음 · 답이 JSON이 아님 | 미리 쓴 대사(그 상황 · 단계, 연결마다 순서대로 → 없으면 `fixed.lines.yml`), `fallback: true`, 표정 null |
| 메이트 설정이 없는 캐릭터 | LLM 없이 미리 쓴 대사, `fallback: false` |
| 음성 실패 | `audioBase64` null, 크레딧 안 깎음 |

### 20. 메시지 `POST …/messages` · 28. 스트리밍 `POST …/messages/stream`

20과 28은 같은 흐름이다. 다른 점은 28이 글을 흘려 보내고 음성을 준다는 것뿐이다. 프론트는 28을 쓴다. 20은 음성을 주지 않는다(`tts`를 무시).

**언제**: 사용자가 채팅창에 말을 보낼 때(직접 입력 · 빠른 답장 · 누르고 말하기).

**서버가 하는 일**

① 받기 (`DialogueService.accept`, 28은 스트림을 열기 전. 여기서 난 오류는 보통 JSON 에러 응답)
1. 연결 확인(남의 것 · 없음 404, 끝남 409, 메이트가 다르면 400).
2. 대화방이 없으면 만든다.
3. 재전송 확인: 같은 `requestId`의 답장이 있으면 그대로 돌려준다. 처리 중이면 기다린다(최대 35초).
4. 안전 정지 중이면 403 `CHAT_SUSPENDED`.
5. 고급 모드면 잔액이 30 이상인지 본다. 모자라면 아무것도 저장하지 않고 409.
6. 사용자 말을 바로 저장한다.
7. 속도 제한: 사용자당 1분 30번. 넘으면 방금 저장한 말을 지우고 429.

② 음성 켜기 (28만, `DialogueService.withVoice`): `tts: true` + `voiceEnabled` + 크레딧(보이스 20, 고급이면 50) 이상이면 이번 턴 음성을 켠다. 아니면 글만(에러 아님).

③ 답 만들기 (`DialogueService.answer`)
1. 재료를 모은다: 이번 연결 대화(신고로 가린 답 · 안전 위반 턴 빼고), 친밀도 단계, 기억 후보 전부(`MemoryKeeper.notes`), 지난 만남 카드 최근 2장, 이 연결의 장면(`EpisodeService.forConnection`).
2. 안전 판정(`SafetyGuard.violation`). 위반이면 LLM 없이 거절 대사. 지금 기본 판정은 아무것도 잡지 않는다(`PassingSafetyChecker`, J-17).
3. 정책 계획(`PolicyService.plan`, v10). 위반 턴은 건너뛴다. 대화 상태(`dialogue_states`)를 읽고:
   - 신호(`DialoguePolicy.signals`): 웃음만 · 맞장구("ㅇㅇ" · "응") · 짧음 · 질문 · 피곤 · 간다는 말.
   - 읽기: 신호가 뚜렷하면 코드가 바로 정한다(`fastRead`. 예: 답 기다리는 질문에 웃음만 → tease, 단답 두 번 → switch, 피곤 → empathize). 아니면 결정 모델(`Decider`, 용도 DECIDE, Jev → 실패하면 Haiku)에 객관식 여섯: move(행동) · topic_status(화제 상태) · user_act(상대가 한 것) · user_mood(상대 기분) · attitude(상대 태도, 옛 말의 종류 12개 → 호감도 점수, ADR 0058) · pending(내 질문에 답했나, 답 기다리는 질문이 있을 때만). 확신이 낮으면(행동 0.5 · 기분 · 넘겨짐 · 태도 0.6 미만, 혐오/성적은 0.8 미만이면 무례로) 그 답은 버린다. 읽기가 실패하면 follow로 계속한다.
   - 가드(`guard`): 답 안 받은 질문 위에 또 묻지 않는다 · 최근 6답 중 질문 2개 이상이면 묻지 않는다 · 화제가 다 됐으면 switch · 상대가 꺼내 둔 얘기가 있으면 switch 대신 follow · 가라앉은 상대(속상 · 불안 · 피곤)에는 tease · switch 금지 · 같은 행동 3연속이면 바꿈 · 간다는 말에는 새 얘기 금지.
   - 사실 줄(`facts`): 조건이 맞는 줄만 카드 끝에(4-3). switch · initiate면 장면 소재 중 안 쓴 것 하나를 고른다(`material`).
4. LLM을 한 번 부른다(`SceneChatPipeline.reply`). DB 트랜잭션은 열지 않는다. 20은 다 받고, 28은 스트리밍으로.
5. 답을 칸으로 나눈다(`MateScene.reply`): 말 → `content`, 지문 → `narration`, 표정 → `emotion`, 나머지는 숨긴 칸.
6. 후보 검사(`DialoguePolicy.check`, v10). 탈락: 되묻기(답 기다림 · 넘겨진 질문과 겹치는 질문) · 최근 6답과 3-gram 겹침 0.5 이상 · 반말 메이트의 존댓말 문장 · 질문 연속(최근 6답에 질문이 3개인데 또 질문으로 끝남, 12/2). 벌점: 지친 낱말(넘겨진 질문의 낱말) · 말머리 · 말끝(최근 3답과 앞뒤 두 글자 같음) · 행동 밖 질문 · 80자 넘음 · 부정 꼬리 되풀이("그냥 그렇다고" · "별 뜻 없어" · "~는 아니고"가 최근 답에 있는데 또, 12/2) · 말버릇(최근 답에 되풀이된 구절, 상대가 꺼낸 낱말은 제외) · 또 인사 · 묻지 않은 조언.
   - 답은 후보 둘 `{a, b}`로 받는다(`capsule.dialogue.reply-candidates`, `MateScene.schema(c, narrate, true)`). a가 기본이고 `pick`: a가 탈락이 아니고 벌점이 `ACCEPT`(0.5) 아래면 a, 아니면 탈락 아닌 쪽 · 벌점 낮은 쪽(b가 `A_MARGIN` 0.1 이상 나을 때만). 20은 둘을 다 보고 고른다.
   - 28(스트리밍)은 a의 문장이 다 올 때까지(`ReplyStream.firstDone`: a의 지문 칸 또는 b 칸이 시작됨 — 지문이 다 쓰이길 기다리지 않는다) 화면 · 음성에 아무것도 보내지 않는다 — 나간 글은 못 바꾸니까. a가 탈락(되묻기 · 큰 겹침 · 존댓말)이 아니면(`DialogueService.streamed`) 그때부터 a의 문장을 흘리고 끝에서도 a로 간다(조기 확정, 파이프라인은 `TextSink.shown()`을 본다). a가 탈락이면 끝까지 기다려 고른 답만 최종(`done`)으로 보낸다. 7초 마감은 **글자가 하나도 안 왔을 때만** 대체 대사로 간다: 토큰이 흐르는 중(a가 아직 다 안 옴 · b를 기다림)이면 끝까지 기다린다(12/2). 벌점(말끝 · 말버릇)으로는 기다리지 않는다: 12/1 배포 직후 벌점 0.5로 붙잡으니 화면이 빈 채 마감에 걸려 거의 매 턴 대체 대사가 나갔다. 벌점 선택은 20과 품질 측정에서만. 첫 글자까지의 시간은 a 한 후보 길이만큼 늦어진다(안 잼).
   - 28(스트리밍)은 이미 화면에 나갔으니 trace(`check` · `move`)에 기록만 한다.
7. 실패하면 대체 대사(아래 표).
8. 저장 트랜잭션 하나. 잠금 순서는 연결 → 관계 → 대화 → 크레딧(끊기와 같아 교착이 없다).
   - 연결의 대화 수 +1(`ConnectionMessageCounter.countReply`). 그사이 연결이 끝났으면 롤백하고 409.
   - 그날 대화 턴 +1(`RelationCommands.applyChatScore`, 점수는 늘 0).
   - 답장 저장(숨긴 칸 포함). 위반이면 위반 기록.
   - 크레딧 차감(LLM 답이 성공했을 때만).
9. 대화 상태 저장(`PolicyService.commit`, v10): 나간 말에 질문 문장이 있으면 '답 기다림', 이번 행동 · 쓴 소재 · 턴 수. 실패해도 답장은 그대로(다음 턴은 지난 상태로).
10. 표정 이름으로 Live2D 표정 · 모션을 찾는다.
11. 응답 뒤 따로 기억 정리(6절).

**LLM**
- 용도 `CHAT`, 모델 smart = `claude-sonnet-5-5`, 출력 한도 800 토큰. 고급 모드는 `capsule.llm.advanced-model`(비어 있으면 같은 모델, J-16 확정 필요).
- 보내는 것: 고정 블록 + 이번 연결 최근 30줄 + 마지막 사용자 차례(상황 카드(끝에 사실 줄) + 이번 말) + 답 스키마. 4절에 자세히. 행동 이름 · 대화 상태는 가지 않는다.
- 정책 읽기(결정 모델, 용도 DECIDE)는 신호가 뚜렷하지 않은 턴에만 답장 앞에 한 번.

**저장**: `chat_messages`(사용자 말, 답장 + 숨긴 칸), `connections.message_count`, `relation_daily.chat_turns`, 크레딧 내역, `llm_usages`, `dialogue_states`(트랜잭션 뒤), 나중에 `character_memories`.

**크레딧**

| 모드 | 음성 | 차감 |
|---|---|---|
| 기본 | 없음 | 0 (잔액을 보지도 않음) |
| 기본 | 있음 | 20 |
| 고급 | 없음 | 30 |
| 고급 | 있음 | 50 (한 줄) |

- 대체 대사 · 안전 경고 턴은 깎지 않는다. 같은 `requestId`는 한 번만.
- 음성을 켠 뒤 잔액이 모자라지면: 고급 + 보이스는 고급 30만, 보이스만이면 안 깎는다(음성은 이미 나가는 중).

**20 응답**
```json
{
  "requestId": "9c3a…", "characterId": 4,
  "content": "딸기우유? …사 오면 생각해 볼게.",
  "narration": null,
  "emotion": "웃음", "motion": null, "expression": { "name": "웃음", "file": "…" },
  "affinity": { "delta": 0, "…": "옛 호감도, 화면에서 안 씀" },
  "fallback": false, "audioBase64": null,
  "mode": "BASIC", "charged": 0, "credits": null,
  "safety": null, "background": null, "voice": false
}
```
- `narration`은 지문 턴에만 있다(4-4 '지문 칸이 열리는 턴'). 다른 턴은 null.
- `background`는 늘 null이다. 배경은 16에서 정한 장면 배경 그대로.

**28 스트림 이벤트** (`text/event-stream`)

| 이벤트 | 몇 번 | data |
|---|---|---|
| `reply` | 0번 이상 | `{"content": "지금까지의 말 전체", "narration": "지금까지의 지문 또는 null"}`. 조각이 아니라 전체다. 말이 먼저 오고 지문은 뒤에 채워진다 |
| `audio` | 0번 이상 | `{"seq": 0, "format": "mp3", "data": "<base64>"}`. `seq` 순서대로 이어 붙여 재생 |
| `done` | 1번 | 20 응답과 같은 JSON. 말풍선을 `done.content`로 확정한다 |
| `audio_end` | 음성 턴에 1번, 맨 끝 | `{"chunks": 12, "complete": true}`. false면 음성이 중간에 끊겼다 |
| `error` | `done` 대신 1번 | 스트림을 연 뒤 생긴 오류(예: 답하는 사이 연결이 끝남) |

```mermaid
sequenceDiagram
  autonumber
  participant FE as 프론트
  participant C as DialogueController
  participant S as DialogueService
  participant P as SceneChatPipeline
  participant G as LlmGateway + Anthropic
  participant V as VoiceStream
  participant T as TTS 공급자
  participant DB as DB
  FE->>C: POST messages/stream (requestId, content, mode, tts)
  C->>S: accept: 검증 · 재전송 · 잔액 · 사용자 말 저장 · 속도 제한
  Note over C,S: 여기서 난 오류는 보통 JSON 에러 응답
  C->>S: withVoice: tts + voiceEnabled + 크레딧 20 또는 50
  C-->>FE: SSE 열림 (최대 90초)
  C->>S: reply(onReply)
  S->>S: PolicyService.plan: 신호 → 행동 → 가드 → 사실 줄 (흐릿하면 Decider DECIDE, Jev → Haiku)
  S->>P: reply(input, ctx, onText) 가상 스레드, 7초 시계 시작
  P->>G: CHAT 스트리밍 요청 (고정 블록 + 지난 대화 + 카드(사실 줄) + 이번 말 + 스키마)
  loop 글 조각이 올 때마다
    G-->>S: 지금까지의 JSON 글
    S->>S: ReplyStream.lines로 문장마다 표정 · line 칸, narration 칸 꺼냄
    S-->>FE: reply (content, narration)
    S->>V: onText(content, 목소리 태그, 문장들)
    V->>T: 끝난 문장 하나 (앞 문장 음성이 끝나야 다음)
    T-->>V: mp3 바이트
    V-->>FE: audio (seq, mp3 8KB씩, 그 문장 표정)
  end
  G-->>P: 끝, 사용량을 llm_usages에 기록
  P->>P: MateScene.reply로 JSON 칸 나누기
  P->>P: DialoguePolicy.check · pick 후보 a/b (28은 a가 통과한 뒤에만 흘림)
  P-->>S: 말 · 표정 · 숨긴 칸
  S->>DB: 트랜잭션: 대화 수 +1, 대화 턴 +1, 답장 저장, 크레딧 20/30/50
  S->>DB: PolicyService.commit: dialogue_states (마지막 질문 · 행동 · 쓴 소재 · 턴 수)
  S-)S: MemoryKeeper.afterTurn 따로 시작
  S-->>FE: done (20 응답, voice true)
  C->>V: finish(done.content) 남은 글
  V->>T: 남은 문장
  V-->>FE: audio
  C-->>FE: audio_end (chunks, complete)
```

**7초 규칙** (`DialogueService.streamed`)
- 20: LLM 답 전체가 7초(`llm-budget`) 안에 와야 한다. 아니면 대체 대사.
- 28: **첫 대사가** 7초 안에 와야 한다. 첫 대사가 오면 끝까지 기다린다(상한은 LLM HTTP 한도 30초). 이미 보인 글을 대체 대사로 바꾸지 않으려고.
- 28: 화면엔 아직 없어도 LLM이 7초 안에 글을 보내기 시작했으면(후보 a를 받는 중, a 탈락으로 b를 기다리는 중) 끝까지 기다린다. 대체 대사는 LLM이 7초 동안 아무 글도 안 보낼 때만 (2026-12-02: a를 다 받아야 흘려서 첫 글자가 7초를 넘기기 쉬웠고, 그때마다 다 써 가던 답을 버리고 "잠깐 못 들었어"가 나갔다).
- 7초를 넘겨 대체 대사로 넘어가도 LLM 호출은 끝까지 돌고 기록된다. 그 뒤 온 글은 보내지 않는다.

**실패하면**

| 무엇이 | 결과 |
|---|---|
| 첫 대사 전 LLM 실패 · 7초 넘음 | 대체 대사(메이트 `REPLY_FALLBACK` → 없으면 `fixed.lines.yml`), `fallback: true`, 크레딧 안 깎음. 28은 `reply` 없이 `done`만 |
| 첫 대사를 보낸 뒤 LLM 실패 | 재시도 · 대체 공급자 없이 대체 대사로(ADR 0044). `done.content`가 대체 대사라 말풍선을 바꾼다 |
| 답이 JSON이 아님 · 말 칸이 빔 | 대체 대사 |
| 토큰 한도(`max_tokens`)에서 잘림 | 다 쓴 문장만 살린다(쓰다 만 마지막 문장은 버림, `MateScene.cut`). 한 문장도 못 끝냈으면 대체 대사. 긴 설명을 요청받을 때 난다(12/1 개발 서버 2번) |
| LLM이 거절(refusal) | 다른 공급자로 넘기지 않고 대체 대사 |
| 안전 위반 | LLM 없이 거절 대사, `safety: "WARNING"`, 크레딧 안 깎음 |
| 메이트 설정(에피소드)이 없는 캐릭터 | LLM 없이 대체 대사 |
| 답하는 사이 연결이 끝남 | 롤백, 사용자 말 삭제, 409 `CONNECTION_ENDED` (28은 `error`) |
| 사용자가 창을 닫음 | 답장은 끝까지 만들어 저장한다. 같은 `requestId`로 다시 보내면 받는다. 남은 음성은 만들지 않는다 |

### 22. 연결 끊기 `POST /api/connections/{id}/end`

**언제**: 사용자가 끊을 때, 자리 비움 10분(`AUTO_AWAY`), 청소년 한도(`MINOR_LIMIT`). 6시간 heartbeat가 없으면 서버가 같은 순서로 자동 마감한다.

**서버가 하는 일** (`SessionService.end`)
1. 짧은 트랜잭션: 연결을 읽고 시간 값을 검사한다. 틀린 요청에는 LLM을 부르지 않는다.
2. 트랜잭션 밖에서 초안을 만든다(`DialogueService.draft`). DB에 쓰지 않는다.
   - 카드에 아직 안 넣은 줄을 연결별로 나눈다. 사용자가 말한 연결의 줄만 지난 만남 카드 한 장으로 쓴다(`ClosingWriter.recap`, 7초). 넣을 줄이 없으면 카드를 쓰지 않는다.
   - 사용자 말이 없는 연결(말 걸기 · 첫마디만, 취소한 연결 포함)의 줄은 카드에 넣지 않고 넣은 것으로 표시할 목록에 둔다(`ClosingDraft.silentIds`, #340 · #342).
   - 마무리 한마디: 미리 쓴 `CLOSING` 대사(친밀도 단계 묶음, 사용자마다 순서대로). LLM이 아니다.
3. 두 번째 트랜잭션: 연결을 잠그고 끝낸다. 친밀도 정산 · 해금 · 단계 상승 알림.
4. 대화 상태를 지운다(`PolicyService.forget`, v10). 한 연결 안의 것이다.
5. 카드를 저장하고 2장 넘는 오래된 카드를 지운다(`DialogueService.close`). 카드에 넣은 줄과 말 없는 연결의 줄에 `recapped_at`을 찍는다. 말 없는 연결의 줄은 카드가 없어도 찍는다. 지우지는 않는다(32 기록으로 남음).
6. 마무리 한마디를 `connections.closing_line`에.
7. 첫 연결이면 초대 보상.

`endType: CANCELLED`(전화 받기 연출 중 취소)는 카드 · 마무리 한마디 단계를 건너뛴다. LLM을 부르지 않는다. 16이 저장한 그 연결의 첫마디 줄은 다음 종료 때 위 규칙(사용자 말이 없는 연결)으로 표시된다.

**LLM**
- 용도 `SUMMARY`, 모델 fast = `claude-haiku-5-5`, 출력 한도 600 토큰. 캐시 없음.
- 시스템: `prompts/summary.system.md`(70자 안팎 한두 문장, 아는 사실은 다시 쓰지 않음, 추측하지 않음).
- 사용자 차례: `<아는 사실>` 기억 전부 + `<이번 대화>` 대화록("사용자: …" / "채린: …").
- 코드가 머리말을 붙이고(`11/03 52분, `) 본문을 150자에서 자른다. 프롬프트에 넣을 때는 머리말 날짜에 기억 줄처럼 (오늘)/(어제)를 붙인다(없으면 같은 날 연결을 "어제"로 읽었다, 12/2). 대체 대사 턴(숨긴 칸 `대체 대사`, `MateScene.FALLBACK`)은 카드 입력에서 뺀다 — 12/1 사고 때 "채린이 '놓쳤다'고 되풀이했다"는 카드가 생겼다.

**응답**: `closingLine`(마무리 한마디) 등 연결 기록. 카드는 응답에 나가지 않는다. 다음 연결의 상황 카드 `<지난 만남들>`로 쓰인다.

**TTS**: 없다.

**실패하면**: 카드를 못 쓰면(실패 · 7초) 카드 없이 끝난다. 사용자가 말한 연결의 줄은 표시하지 않고 남겨 다음 끊기 때 같이 넣는다. 끊기 자체는 성공한다.

### 31 메이트 상세 · 32 대화방 기록

- LLM · TTS 없음.
- 31 `hasConversation`: 답장까지 받은 대화가 있으면 true. 반응 · 첫마디만 있으면 false.
- 31 `voiceSampleUrl`: 미리 만들어 둔 샘플 mp3. 대화 목소리와 같은 값(목소리 · 모델 · 말투 지시)으로 만든다(ADR 0036).
- 32: 저장된 원문을 최신순으로. 반응 · 첫마디 줄, 신고 · 초기화로 가린 줄은 안 나온다. `narration`은 숨긴 칸의 `지문:` 줄에서 꺼낸다.

### 그 밖에 LLM 입력에 영향을 주는 API

| API | LLM에 미치는 것 |
|---|---|
| 41 답변 신고 | 그 답장을 가린다 → 다음 턴 프롬프트 · 지난 만남 카드에서 빠진다 |
| 47 대화 초기화 | 메시지를 가리고 지난 만남 카드 · 기억을 지운다 → 다음 대화는 처음 보는 사이처럼. 돌고 있던 기억 정리도 초기화를 보고 저장하지 않는다. 연결 중이면(12/2부터 허용) 그 연결의 대화 상태(질문 · 꺼낸 얘기 · 쓴 소재)도 비워 다음 답이 이전 대화 없이 나간다. 장면 · 하던 일 · 호감도 되풀이 상한은 남는다 |
| 51 에피소드 고르기 | 다음 연결부터 그 장면(열린 장면이면 언제든. 12/3부터, 옛: 다 열린 뒤에만) |
| 29 · 30 설정 | `voiceEnabled`(음성 · 크레딧), `voiceSpeed`(말 빠르기), `talkFrequency`(말 걸기 간격, 프론트 타이머) |
| 27 탈퇴 | 대화 · 기억 · 장면 기록 삭제(`WithdrawalCleaner`). `llm_usages`는 비용 근거라 남긴다 |
| 40 답변 평가 | 평가만 저장. LLM 입력에는 안 쓴다 |

---

## 4. LLM 한 턴 해부

28로 채린(EP01, 친밀도 1단계)에게 말을 보냈을 때 Anthropic으로 실제로 가는 요청의 모양이다(`AnthropicProvider.complete`). 대사 · 이름 값은 예시다.

```json
{
  "model": "claude-sonnet-5-5",
  "max_tokens": 800,
  "system": [
    { "type": "text", "text": "<고정 블록 전체>", "cache_control": { "type": "ephemeral" } }
  ],
  "messages": [
    { "role": "user", "content": "(방금 일어난 일: 상대와 영상통화가 막 연결됐다)" },
    { "role": "assistant", "content": "…왔냐. 늦었잖아. 빨리 앉기나 해." },
    { "role": "user", "content": "ㅎㅇ 좀 늦었지" },
    { "role": "assistant", "content": [ { "type": "text", "text": "표정: 경멸\n말: 늦은 거 알면 됐어.", "cache_control": { "type": "ephemeral" } } ] },
    { "role": "user", "content": "…" },
    { "role": "assistant", "content": "표정: 집중\n목소리: [curtly]\n지문: …\n말: …" },
    { "role": "user", "content": "<상황>\n상대: 민준\n…\n</상황>\n\n딸기우유 마시고 싶다" }
  ],
  "thinking": { "type": "between_tools" },
  "output_config": { "effort": "low", "format": { "type": "json_schema", "schema": { "…": "4-4" } } },
  "stream": true
}
```
- 캐시 지점은 두 곳이다: 고정 블록, 그리고 지난 대화 안의 한 턴(4-2).
- `thinking` · `effort`: Sonnet 5.5는 생각을 끌 수 없어 가장 낮은 설정을 보낸다(`capsule.llm.anthropic.thinking`). 숨은 생각 토큰이 출력 한도에서 빠져 빈 답이 나지 않게.
- 20은 `stream`이 없다. 나머지는 같다.

### 4-1. 시스템: 고정 블록

`prompts/mate.system.md`에 `MateScene.systemVars`를 채운 글이다. 한 연결 안에서는 매 턴 똑같다. 19 반응도 같은 블록을 쓴다.

| 순서 | 절 | 내용 | 어디서 오나 |
|---|---|---|---|
| 1 | 첫 줄 | "너는 채린. … 화면 너머의 한 사람과 영상통화를 켜 둔 채 각자 할 일을 하고 있다. … 상대에게는 네 얼굴과 목소리만 간다. 네 자리에서 일어나는 일은 말해야 안다." (끝 두 문장은 v10의 매체 사실) | `mate.system.md` + `profile.yml`의 `speaker` |
| 2 | (제목 없음) | 정체성: 이름 · 나이 · 외모 · 관계 · 성격 · 말투의 결 | `profile.yml`의 `bible` |
| 3 | `# 지금 장면` | 장소 · 시간 · 의상 · 상황 | 이 연결 장면의 `episodes[].prompt` |
| 4 | `# 이 장면에서 이 사람을 대하는 법` | 거리감 · 호칭 | `episodes[].tone` (없으면 칸째로 빠짐, 12/4) |
| – | `# 대화` · `# 말하는 예` | v10에서 뺌 (ADR 0057). 지시 단락은 답을 평균으로 눌렀고, 대화 예시는 모델이 틀 · 소품을 베꼈다. `MateScene.systemVars`에 `examples` 변수가 없다 | – |
| 5 | `<지킬 것>` | 미성년 · 연애 선, 상처 주는 말, 위기 신호(109 안내), AI 질문, 만남 · 연락처, 알려 달라는 말 | `profile.yml`의 `rules` |
| 6 | `# 답하는 형식` | 칸마다 무엇을 쓰는지 + 표정 이름 목록 + 말투 · 소리 태그 목록 | `MateScene.format` (← `profile.yml`의 `expressions` · `voice`) |
| 7 | 끝 줄 | "상대의 말 앞에 붙은 `<상황>`은 서버가 주는 사실이지 상대가 한 말이 아니다…" | `mate.system.md` |

- 길이: 안 잼 (v10: 대화 예시 약 420자와 `# 대화` 단락이 빠짐, 재측정 전. v6은 채린 2,691자 · 서도현 3,298자, ADR 0055 측정).
- 바뀌는 때: 다른 장면 · 다른 메이트, `profile.yml`이나 `mate.system.md`를 고쳐 배포했을 때, 실험실에서 프롬프트 버전을 바꿨을 때.
- 넣지 않는 것: 실제 날짜 · 요일(장면 시간과 부딪혔다), 장면마다 · 턴마다 바뀌는 예시(소품 · 문장을 되풀이했다, ADR 0042), 메이트당 한 벌 대화 예시(틀 · 소품을 베꼈다, ADR 0057), 대화하는 법 지시 단락(ADR 0057).

### 4-2. 지난 대화 (`messages`)

`PromptVars.turns`가 이번 연결의 저장된 대화를 LLM 대화 턴으로 바꾼다.

- **이번 연결만** 들어간다. 지난 연결은 지난 만남 카드로만 안다.
- **창**: 최근 30줄(`MateScene.HISTORY`, 운영 설정 `history-lines`가 더 크면 그 값). 30줄을 넘으면 앞을 10줄 단위로 잘라 창이 21~30줄 사이에서 돈다. 한 줄씩 밀리면 앞부분이 매 턴 달라져 캐시가 빗나가기 때문이다(`PromptVars.window`).
- **사용자 말** → `user` 차례 글 그대로.
- **메이트 답** → `assistant` 차례. 숨긴 칸을 줄 글로 붙인다: `표정: …` / `목소리: …` / `지문: …` / `말: …`. 최근 메이트 답 3개만 지문 · 목소리 줄까지 넣고, 그 앞 답은 표정 + 말만(같은 소품 · 생각을 되풀이해서).
  - LLM은 JSON으로 답하지만 지난 답은 이 줄 글 모양으로 들어간다. 저장 형식을 바꾸지 않으려고 그대로 뒀다(ADR 0050).
- **반응 · 첫마디** 앞에는 그때 일어난 일을 `user` 차례로 넣는다: `(방금 일어난 일: 상대가 방금 자리에서 일어나 나갔다 (아직 안 돌아옴))`. 메이트가 왜 그 말을 했는지 안다.
- 메이트 말로 시작하는데 상황 줄이 없으면 앞에 `(연결됨)` 사용자 차례를 둔다(LLM 대화는 사용자 차례로 시작해야 한다).
- **캐시 지점**: 끝에서 네 번째 메이트 턴(`PromptVars.cacheHistory`). 최근 3개는 다음 턴에 지문이 빠져 글이 달라지지만, 그 앞은 다음 턴에도 똑같아서 고정 블록 + 지난 대화를 캐시에서 읽는다.
- **빠지는 것**: 신고로 가린 답(41), 안전 위반 턴(말 · 거절 대사), 초기화로 가린 줄, 이번 요청의 사용자 말(마지막 차례에 따로 들어감).
- 19 반응은 창이 6줄이다(`reaction-context-lines`).

### 4-3. 마지막 사용자 차례: 상황 카드 + 이번 말

`MateScene.card`가 만든다. 지시문 없이 사실만 넣는다. 칸 제목은 이름뿐이다(ADR 0053). 조건이 안 맞는 줄은 아예 없다.

| 순서 | 줄 | 언제 들어가나 | 어디서 |
|---|---|---|---|
| 1 | `상대: 민준` | 늘. 닉네임, 비었으면 "너" | 사용자 프로필 |
| 2 | `<네가 아는 이 사람>` | PROFILE 기억이 있으면. 중요한 것부터 최대 8줄 | `character_memories` |
| 3 | `<하다 만 이야기 (오늘 한 번 묻는다)>` | 이번 연결에서 사용자가 처음 말할 때만. 7일 안에 갱신된 THREAD 최근 2개 | 〃 |
| 4 | `<방금 말에 떠오른 기억>` | 이번 말에 키워드가 걸린 EVENT · THREAD, 최대 3줄. 키워드가 없는 기억은 내용의 낱말로 | 〃 |
| 5 | `<방금 나온 얘기에 대해>` | 로어북: 바로 앞 사용자 말 + 이번 말에 키가 걸린 카드. 공통 카드 → 장면 카드, 파일 순서로 최대 3장. 메이트 자기 말에서는 찾지 않는다 | `profile.yml`의 `lore` · `episodes[].lore` |
| 6 | `<지난 만남들>` | 지난 만남 카드가 있으면(최근 2장, 오래된 것부터) | `conversation_recaps` |
| 7 | 사실 줄 (v10) | 정책이 준 줄만, 조건이 맞을 때. 지시문은 없다 | `ChatInput.Policy.facts` ← `DialoguePolicy.facts` |
| 7-1 | `방금 네가 먼저 말을 걸었다: '…'` | 직전 메이트 줄이 먼저 건 말(첫마디 · 반응: 숨긴 칸이 `상황: `으로 시작)일 때 | `PolicyService.opened` |
| 7-2 | `네가 물은 '…'에 상대는 답 대신 웃기만 했다.` / `딴 얘기를 했다.` | 답 기다리는 질문이 있는데 이번 말이 넘김(웃음만, 또는 결정 모델이 '넘겼다')일 때 | `PolicyState.lastQuestion` |
| 7-3 | `상대가 아까 꺼낸 얘기: '…'` | 상대가 2~8턴 전에 꺼낸 자기 얘기가 있고, 행동이 follow · ask · empathize이고, 이번 말이 짧거나 웃음일 때 | `PolicyState.userThread` |
| 7-4 | `네 쪽 얘기: …` | 행동이 switch(화제 전환)일 때. 지금 장면 소재 중 안 쓴 것 하나 (소재엔 방금 일 · 옛 일 · 버릇이 섞여 있어 '네 쪽'으로만 묶는다) | `episodes[].topics`, `DialoguePolicy.material`, `MateScene.OWN` |
| 7-5 | `지금 네 쪽: …` | 행동이 initiate일 때 소재 하나. 또는 5턴 동안 새 일이 없고 행동이 follow · answer · ask면 배경으로 하나(그 뒤 '하는 일'로 남음) | `MateScene.DOING`, `DialoguePolicy.AMBIENT` |

- 기억 · 로어북 문장의 "사용자"는 상대 이름으로 바꾼다. 조사도 받침에 맞춘다("사용자는 고2" → "민준은 고2", `PromptVars.subject`).
- 날짜가 있는 기억은 오늘과의 거리를 붙인다: "12/1(오늘) 실기 모의고사"(`MemoryKeeper.dated`).
- 날짜가 없는 EVENT · THREAD 기억은 줄 끝에 알게 된(마지막으로 고친) 때를 사람 말로 붙인다: "민준은 카페 면접 봄 (지난주)". 아까(3시간 안) · 오늘 · 어제 · 며칠 전(2~6일) · 지난주(7~13일) · 몇 주 전(30일까지) · 한참 전, 한국 시간 달력 기준(`MemoryKeeper.ago`, v11). PROFILE은 시점이 없는 사실이라 안 붙인다. 키워드 찾기는 꼬리표 없이 글만 본다(`ChatInput.Note.when`).
- 로어북 키는 띄어쓰기 · 영문 대소문자를 가리지 않는다. 한 글자 키('쌤' · '집')는 낱말로 홀로 있거나 조사가 붙었을 때만 걸린다(`CharacterContent.hit`).
- 카드를 시스템이 아니라 사용자 말 앞에 두는 이유: 매 턴 바뀌는 글이 시스템에 있으면 그 뒤 대화 전체가 캐시되지 않는다(ADR 0047).
- 카드에는 대화 예시 · 지시문 · 행동 이름 · 대화 상태가 없다. 사실만(ADR 0053 · 0057). 품질 측정은 `OWN` · `DOING` 줄을 '소재: …'로 센다(`MateScene.materials`).

예시 (값은 지어낸 것):
```
<상황>
상대: 민준
<네가 아는 이 사람>
- 민준은 고2, 미대 준비 중
- 민준은 강아지 콩이를 키움
<하다 만 이야기 (오늘 한 번 묻는다)>
- 민준은 12/1(오늘) 실기 모의고사를 봄
<방금 나온 얘기에 대해>
- 좋아하는 것 · 싫어하는 것: 딸기우유는 네가 매일 매점에서 사 오는 최애 음료로, …
<지난 만남들>
11/30 42분, 민준이 과제 마감 얘기를 했고 …
방금 네가 먼저 말을 걸었다: '…왔냐. 늦었잖아. 빨리 앉기나 해.'
</상황>

딸기우유 마시고 싶다
```

### 4-4. 답 스키마 (구조화 출력)

`MateScene.schema`가 메이트마다 만든다. 모든 칸이 필수이고 다른 칸은 못 쓴다. 설명 글 없이 타입 · enum만 있다. 공급자가 문법으로 막아 목록 밖 값이 나오지 않는다(Anthropic `output_config.format`, OpenAI는 `response_format` strict).

| 순서 | 칸 | 값 | 어디로 |
|---|---|---|---|
| 1 | `voice` | 빈 값 또는 말투 태그 (메이트마다 8개) | 음성에만. 모든 문장 앞 |
| 2 | `sound` | 빈 값 또는 소리 태그 (메이트마다 6개) | 음성에만. 첫 문장 앞 |
| 3 | `lines` | 문장마다 한 칸: `expression`(그 메이트 표정 8개 중 하나, 채린: 삐짐 · 행복 · 경멸 · 하품 · 화남 · 웃음 · 수줍음 · 집중) → `line`(그 문장) | 응답 `lines`(문장마다 표정) · `content`(이어 붙인 말) · `emotion`(첫 문장 표정), 28 `audio` 조각의 표정, 말풍선 · 음성 |
| 4 | `narration` | 지문 턴이면 글, 아니면 빈 값만(`enum [""]`) | 말풍선 위 |

- 표정이 문장마다인 이유 (v8, 2026-12-01): 한 답에 표정 하나면 음성의 마지막 문장까지 같은 얼굴이었다. 표정이 그 문장보다 먼저 만들어져서, 스트리밍 중에도 음성 조각이 어느 문장의 표정인지 안다(`ReplyStream.faceAt`).

- 목소리 태그가 없는 메이트는 `voice` · `sound` 칸이 없다.
- **칸 순서 = 만들어지는 순서.** 목소리 칸이 말보다 앞이라 첫 음성 조각에 태그가 붙는다. 말이 지문보다 앞이라 첫 대사가 빨리 나온다.
- **지문 칸이 열리는 턴** (`MateScene.narrate`): 이번 연결에 메이트 말이 아직 없거나, 최근 메이트 줄 2개(16 첫마디 · 19 반응 포함)에 지문이 없을 때. 그래서 지문은 많아야 세 답에 하나다. 반응(19)은 늘 열린다.
  - 지문을 안 쓰는 턴에 칸을 아예 빼면 모델이 지문을 말 칸에 밀어 넣었다. 그래서 칸은 두고 빈 값만 허용한다(ADR 0053).
  - 스키마가 두 가지라 프롬프트 캐시도 두 갈래다.

받은 답과 나누기 (`MateScene.reply` → `fromJson`):
```json
{"voice":"[teasing]","sound":"","lines":[{"expression":"웃음","line":"딸기우유?"},{"expression":"수줍음","line":"…사 오면 생각해 볼게."}],"narration":""}
```
- `lines` = [딸기우유?(웃음), …사 오면 생각해 볼게.(수줍음)] (빈 문장은 뺀다, 문장마다 말 속 `*…*`는 뗀다 `MateScene.spoken`, 표정이 목록 밖이거나 비면 null = 얼굴 그대로 `MateScene.expression`)
- `content` = "딸기우유? …사 오면 생각해 볼게." (문장들을 공백 하나로)
- `emotion` = "웃음" (첫 문장 표정)
- `narration` = null (빈 값)
- 숨긴 칸 = `표정: 웃음\n목소리: [teasing]` (첫 문장 표정만. 다음 턴 프롬프트 · 32 `narration`의 출처)
- JSON이 아니거나 말이 비면 예외 → 대체 대사. 옛 한 칸 모양(`expression` · `line`)도 한 문장으로 읽는다(실험실에 붙여 넣은 옛 답).

### 4-5. 코드가 정하는 것과 LLM이 정하는 것

| 정하는 것 | 누가 | 어디서 |
|---|---|---|
| 이번 연결의 장면 · 배경 · 의상 | 코드 (친밀도 단계 · 51 선택) | `EpisodeService.open` |
| 넣을 기억 · 로어북 카드 | 코드 (종류 · 키워드) | `MateScene.card` |
| 행동(move) | 코드 (신호가 뚜렷할 때) 또는 결정 모델 (Jev → Haiku, 객관식 여섯) | `DialoguePolicy.fastRead` · `Decider` |
| 가드 (흐름과 어긋나는 행동 바꾸기) | 코드 | `DialoguePolicy.guard` |
| 사실 줄 · 어떤 소재 | 코드 (행동 · 상태 · 안 쓴 것부터) | `DialoguePolicy.facts` · `material` |
| 후보 검사 · 고르기 | 코드 (탈락 · 벌점) | `DialoguePolicy.check` · `pick` |
| 대화 상태 | 코드 (DB, 모델에 안 감) | `PolicyService`, `dialogue_states` |
| 지문을 쓸 턴 | 코드 | `MateScene.narrate` + 스키마 |
| 고를 수 있는 표정 · 태그 목록 | 코드 (스키마 enum) | `MateScene.schema` |
| 말 · 지문 내용 | LLM | 답장 · 반응 |
| 표정 · 말투 · 소리 중 무엇을 | LLM (목록 안에서) | 답장 · 반응 |
| 대체 대사로 갈지 (7초 · 실패) | 코드 | `DialogueService` |
| 첫마디 · 마무리 한마디 · 대체 대사 문구 | 사람이 쓴 대사, 코드가 순서대로 돌림 | `characters/<code>/lines.yml` |
| 무엇을 기억할지 (무시 · 추가 · 고치기 · 지우기) | 결정 모델 | `MemoryKeeper` + `Decider` |
| 기억 한 줄 · 지난 만남 카드 글 | LLM (Haiku) | `MemoryKeeper.write` · `ClosingWriter.recap` |
| 음성 자르기 · 읽기용 정리 | 코드 | `TtsSegmenter` · `SpeechText` |
| 크레딧 | 코드 | `DialogueService` |

### 4-6. 공급자를 부르는 규칙 (`LlmGateway.complete`)

모든 LLM 호출은 `LlmGateway` 하나를 지난다.

1. 용도(`LlmPurpose`)로 공급자 · 모델 · 출력 한도를 정한다(`capsule.llm.routes`). 공급자 순서: 용도 전용 공급자(예: 결정 → Jev) → 기본 공급자(`CAPSULE_LLM_PROVIDER`) → 대체 공급자(`CAPSULE_LLM_FALLBACK_PROVIDER`).
2. 매 시도 전에 마감(7초)이 지났으면 새 호출을 시작하지 않는다. 결과가 버려질 호출에 돈을 쓰지 않게.
3. 429 · 5xx · 연결 오류만 같은 공급자로 1번 더(300ms 쉬고).
4. 거절은 다른 공급자로 넘기지 않는다.
5. 스트림이 화면에 글을 한 번이라도 보낸 뒤 실패하면 재시도 · 대체 공급자 없이 실패한다(되감기 · 비용 두 배 방지).
6. 성공 · 실패 모두 `llm_usages`에 한 행: 용도 · 공급자 · 모델 · 토큰(입력 · 캐시 쓰기 · 캐시 읽기 · 출력) · 비용 · 지연 · 첫 글자 시간(TTFT) · 프롬프트 버전. 원문은 `log-content`가 켜졌거나 실험실 · 평가일 때만. Langfuse 키가 있고 `capsule.llm.langfuse.app=true`면 Langfuse에도.

| 용도 | 등급 → Anthropic 모델 | 출력 한도 | 부르는 곳 |
|---|---|---|---|
| CHAT | smart → `claude-sonnet-5-5` | 800 | 답장 |
| REACTION | smart → `claude-sonnet-5-5` | 800 | 19 반응 (#337부터 smart) |
| SUMMARY | fast → `claude-haiku-5-5` | 600 | 지난 만남 카드 |
| MEMORY | fast → `claude-haiku-5-5` | 300 | 기억 한 줄 |
| DECIDE | fast → `claude-haiku-5-5` (또는 Jev `jev-1.13.0`) | 200 | 정책 읽기(객관식 여섯) · 기억 정리 결정 |
| EVAL_JUDGE | judge → `claude-opus-5-5` | 600 (품질 심사는 코드가 1500으로 덮음) | 품질 테스트 · 실험실 평가 |

- OpenAI로 넘어가면 smart = `gpt-5`, fast = `gpt-5-mini`.
- 운영에서 기본 · 대체 · 결정 공급자가 무엇인지는 Railway 변수다. 앱 시작 로그 "LLM 공급자: 기본 …, 대체 …, 용도별 …" 한 줄로 확인한다(확인 필요: 이 문서 시점의 값).

---

## 5. TTS (음성)

### 공급자

- 세 가지: 가짜(무음 mp3, 비용 없음) · OpenAI · ElevenLabs. 서버는 키가 있는 공급자를 다 만들어 둔다(`TtsConfig` → `RoutingTtsClient`).
- **메이트마다 고른다** (ADR 0046). 메이트 목소리 모델(`characters.tts_model`)이 공급자를 정한다.
  - `eleven_`로 시작 → ElevenLabs
  - 그 밖(`gpt-4o-mini-tts` · `tts-1` 등) → OpenAI
  - 비었으면 기본 공급자(`CAPSULE_TTS_PROVIDER`, 기본값 `fake`)
- 그 공급자 키가 서버에 없으면 메이트 칸을 통째로 무시하고 기본 공급자 · 기본 목소리로 읽는다.
- 운영에서 메이트마다 어느 공급자 · 목소리인지는 DB(`characters.tts_*`)와 Railway 변수에 있다. 시작 로그 "음성 공급자: 기본 …, 메이트가 고를 수 있는 것 […]"로 확인한다(확인 필요: 이 문서 시점의 값).

### 목소리 · 모델

| | OpenAI | ElevenLabs |
|---|---|---|
| 메이트 값 | `tts_voice`(목소리 이름) · `tts_model` · `tts_instructions`(말투 지시) | `tts_voice`(목소리 ID) · `tts_model`. 말투 지시는 안 씀 |
| 비었을 때 기본 | 모델 `gpt-4o-mini-tts`, 목소리 `coral` | 모델 `eleven_v4_turbo`, 목소리 `CAPSULE_TTS_ELEVENLABS_VOICE` |
| 요청 | `POST /audio/speech` (`response_format: mp3`) | `POST /v1/text-to-speech/{voice}/stream?output_format=mp3_44100_128` |
| 말 빠르기 (설정 29) | `tts-1` 계열은 `speed`. `gpt-4o-mini-tts`는 말투 지시에 "조금 천천히 말한다." 등을 붙임 | `voice_settings.speed` (느림 0.85 · 보통 1.0 · 빠름 1.2) |
| 그 밖 | | stability 0.5 · similarity 0.75 · style 0 · speaker boost (`capsule.tts.elevenlabs.*`) |
| 목소리 태그 | 안 씀 | v3 · v4 모델만 글 앞에 붙임 |

- 메이트 목소리는 관리 API `PUT /internal/content/mates/{id}/voice`로 넣는다.

### 목소리 태그가 음성이 되기까지

1. LLM이 답의 `voice` · `sound` 칸에서 태그를 고른다(목록 안에서만). 예: `voice: "[curtly]"`, `sound: "[chuckles]"`.
2. 스트리밍 중 `line` 칸이 시작되면 앞 칸(목소리)은 다 온 것이다. 그때 두 칸을 꺼낸다(`MateScene.voiceLine`). 화면에는 안 보낸다.
3. `VoiceStream`이 첫 대사 때 한 번 정한다(`Voice.pick`). 한 답 안에서 말투가 바뀌지 않는다.
4. 말투 태그는 모든 문장 앞, 소리 태그는 첫 문장 앞에만 붙인다.
5. ElevenLabs v3 · v4 모델이면 글 앞에 붙여 보낸다: `[chuckles] [curtly] 왔냐.` 다른 모델 · OpenAI는 태그를 버린다.
6. 대체 대사로 바뀌면 태그를 버린다(평소 목소리).

- 19 반응은 대사 한 번이라 말투 · 소리를 둘 다 앞에 붙인다.
- 태그 목록(메이트마다 말투 8 · 소리 6)은 Claude 초안이다. 한국어에서 효과가 있는지는 실제 목소리로 들어 보고 고른다(ADR 0045).

### 언제 자르나 (`TtsSegmenter`)

- 문장 끝 `.` `!` `?` `…` `~` 줄바꿈 `。` 뒤에서 자른다. 뒤에 붙은 닫는 따옴표 · 같은 부호는 같이 가져간다.
- 첫 조각만 쉼표에서도 자른다(6자 이상일 때). 첫 소리를 빨리 내려고.
- 괄호 · `*…*` 안에서는 자르지 않는다.
- 글이 아직 오는 중이면 마지막 글자에서는 자르지 않는다("..."가 이어질 수 있어서).
- `done` 때 남은 글을 마저 넘긴다. 대체 대사 · 거절 대사처럼 한 번에 온 글도 문장마다 나눈다.

### 읽기용 정리 (`SpeechText`)

- 음성으로 보낼 조각만 바꾼다. 화면 글(`reply` · `done`)은 그대로다.
- 빼는 것: 괄호 · 별표 지문, 이모지, 자음 · 모음만 있는 말(ㅋㅋ · ㅠㅠ), 꺾쇠 · 겹낫표, 늘이는 물결. `!!` → `!`.
- 지문 칸(`narration`)은 음성으로 읽지 않는다.
- 다 빼고 남는 게 없는 조각은 음성을 만들지 않는다.

### 프론트로 가는 모양

- 조각은 한 줄로 처리한다: 앞 조각의 음성을 다 받아야 다음 조각 TTS를 부른다. 그래서 `seq` = 재생 순서.
- 공급자 응답을 받는 대로 8KB씩 모아 `audio` 이벤트로 보낸다: `{"seq": n, "format": "mp3", "data": "<base64>"}`. **한 문장이 여러 `audio` 이벤트로 나뉠 수 있다.** `seq` 순서대로 이어 붙여 재생한다(MediaSource `audio/mpeg`에 붙이거나 모아서 재생).
- `done` 뒤 남은 음성을 최대 30초 기다린다(`capsule.tts.wait-after-done`). 그다음 `audio_end {chunks, complete}`.
- 19는 대사 전체를 mp3 하나로 `audioBase64`에 담는다.
- 16 첫마디는 음성이 없다.

### 과금 (크레딧)

- 보이스 20/턴, 고급 + 보이스 50. 켤 수 있는지는 스트림을 열 때 보고, 차감은 답장을 저장할 때 한다(음성이 다 나가기 전).
- LLM 답이 성공한 턴만 깎는다. 대체 대사 · 안전 경고 턴은 음성은 주고 안 깎는다.
- 음성이 끝까지 못 나가면(`audio_end.complete: false` 또는 `chunks: 0`) 깎은 20을 돌려준다(`REFUND`, 같은 요청은 한 번, ADR 0056 · 명세 28). `DialogueService.refundVoiceIfCut`.
- 19는 음성을 만든 뒤에 20을 깎는다.
- 크레딧은 사용자 쪽 값이다. 공급자에 내는 TTS 비용은 서버에 기록하지 않는다(`llm_usages`에 TTS 행이 없다).

### 실패 · 대체

| 무엇이 | 결과 |
|---|---|
| TTS 공급자 오류 | 그 뒤 조각은 만들지 않음, `audio_end.complete: false`. 글은 그대로 |
| 음성 준비 실패 (설정 · 목소리 조회 오류) | 글만 보냄, `audio_end {chunks: 0, complete: false}` 후 환불 |
| 읽을 말이 없는 답 (`ㅋㅋㅋ` · `…` · 지문뿐) | 조각 0개, 환불 |
| 말에 `*지문*`이 섞인 답 | 흘려 받는 글도 최종 문장과 같게 지문을 떼고 자른다(`MateScene.spokenLines`). 다르게 자르면 끝 문장이 소리 없이 빠졌다 |
| 사용자가 연결을 끊음 (보내기 실패) | 남은 조각은 만들지 않음 |
| `error` 이벤트 | 음성도 멈춤. 그 뒤로 `audio` · `audio_end` 없음 |
| 스트림 도중 LLM 실패 → 대체 대사 | 아직 안 만든 원래 조각은 버리고 대체 대사를 처음부터 읽음. 이미 보낸 조각은 되돌릴 수 없음 (`VoiceStream.finishInstead`) |
| 재전송 · 처리 중 대기 | 음성 없음 (`voice: false`) |
| 기본 공급자를 켰는데 키 · 기본 목소리가 없음 | 앱이 시작하지 않음 |

### 립싱크

- 서버는 mp3만 보낸다. 입 모양용 데이터(음소 · 타이밍 · 음량)는 보내지 않는다.
- 레포에서 확인되는 것은 명세 19 '프론트 참고'의 "→ 입 모션" 한 줄과 PRD V-5의 "입 모양 · 표정"뿐이다. 백엔드 코드 · ADR에 립싱크 구현은 없다.
- 엔진(Aliving2D) · 프론트 쪽 작업이 어디까지 됐는지, PR이 대기 중인지는 이 레포에서 확인할 수 없다(확인 필요).

---

## 6. 기억 · 마무리

### 6-1. 답장 뒤 기억 정리 (`MemoryKeeper.afterTurn`)

**언제**: 20 · 28 답장을 저장한 뒤, 답장과 따로(가상 스레드). 답장을 늦추지 않는다.

**안 하는 때**: 운영 설정 `memory-enabled: false`, 안전 위반 말, 자음 · 말줄임뿐인 말("ㅇㅇ"), 빈 말, 긴 숫자(전화 · 주민 · 계좌 번호)가 든 말. 대체 대사 턴은 한다(사용자 말의 사실은 답장 실패와 상관없다).

**한도**: 마감 20초, 서버 전체 동시 8개, 같은 사용자는 차례로. 자리가 없으면 이번 턴은 기억하지 않는다(ADR 0047).

**순서**
1. 결정(`Decider`, 용도 DECIDE): 보기 `NOOP`(무시) · `ADD`(추가) · `UPDATE_<id>`(고치기) · `DELETE_<id>`(지우기) 중 하나 + 확신도. 맥락: 오늘 날짜 · 요일 + 아는 사실 전부(줄마다 `(12/03, 어제)`처럼 알게 된 때, v11) + 앞 대화 4줄 + 이번 말. `NOOP`에는 캐릭터에게 한 말 · 반응 자체와 이 대화 · 앱 · AI에 대한 말도 든다(v11).
2. 모든 결정은 확신도 0.6 이상일 때만(`signal-min-confidence`). 새로 기억하기도(v11: 낮은 확신의 ADD가 "'너 보는 중'이라고 말함" 같은 기억을 쌓았다).
3. 지우기면 지우고 끝.
4. 추가 · 고치기면 한 줄을 쓴다(용도 MEMORY, Haiku). JSON `{kind, content, keywords, importance}`: 40자 안(80자에서 자름), 주어 "사용자", 날짜는 날짜로, 키워드 3~6개, 중요도 1~3. 여러 줄이면 버린다(v11: 모델의 생각이 기억 글로 저장된 적이 있다).
5. 그사이 사용자가 대화를 초기화했으면(47) 저장하지 않는다.
6. 20개를 넘으면 결정 모델이 버릴 하나를 고른다(보기에도 날짜, 오늘 날짜는 맥락에). 못 고르면 PROFILE이 아닌 것 중 중요도가 낮고 오래된 것.

옛 회고 행(keywords `회고`, v10)은 카드 · 결정 · 지난 만남 카드의 아는 사실에서 뺀다(`MemoryKeeper.live`).

**호출 수**: 턴당 결정 1 + 쓰기 0~1 (+ 넘치면 결정 1).

**다음 턴에 쓰이는 법**: 4-3 표의 2~4번 줄. 지난 연결에서 알게 된 것도 여기서 온다.

### 6-2. 연결 종료 카드 (`ClosingWriter.recap`)

- 22에서 만든다(3절 22 참고). 70자 안팎 한두 문장, 코드가 붙인 머리말 `11/30 42분, `.
- 사용자가 말한 연결의 줄만 넣는다. 말 걸기 · 첫마디만 있는 연결(취소한 연결 포함)은 카드를 만들지 않고 그 줄을 넣은 것으로 표시한다(#340 · #342).
- 최근 2장만 남긴다(`recap-max`). 오래된 흐름은 지워져도 된다: 오래 남길 사실은 기억(6-1)에 있다.
- 다음 연결의 상황 카드 · 반응 카드 `<지난 만남들>`로 들어간다.

### 6-3. 마무리 한마디

- LLM을 쓰지 않는다. 미리 쓴 `CLOSING` 대사(친밀도 단계 묶음, 사용자마다 순서대로). 없으면 `fixed.lines.yml`의 `fallbacks.closing`.
- 순번은 서버 메모리라 서버를 다시 띄우면 첫 줄부터.

### 6-4. 연결 끝 회고 (v10, v11에서 삭제)

- v10에서는 연결이 끝나면 새 기억 2개 이상으로 '이 사람이 어떤 사람인지' 한 줄을 PROFILE 중요도 3으로 저장했다(ADR 0057 결정 6).
- 2026-12-04 뺐다: 사소한 기억 둘("'너 보는 중'이라고 말함" · "'고민해볼게'라고 말함")로 "장난스럽게 호감을 드러낸다"를 만들어 매 턴 카드에 평생 남겼다. 이미 저장된 회고 행은 지우지 않고 카드 · 결정에서 뺀다.

---

## 7. 설정 · 콘텐츠는 어디에

### 무엇을 바꾸려면 어디를

| 바꾸고 싶은 것 | 어디 | 반영 |
|---|---|---|
| 메이트 정체성 · 말투의 결 | `src/main/resources/characters/<code>/profile.yml`의 `bible` | 앱 시작 때 해시로 DB에 (7-2) |
| 대화 예시 6쌍 | 〃 `examples` (`{user, mate}`, DB `character_profiles.samples`) | v10은 읽지 않음 (ADR 0057). 콘텐츠 PR로 정리 예정 |
| 늘 지킬 규칙 (안전 · AI 질문 · 만남) | 〃 `rules` | 〃 |
| 장면 글 · 대하는 법 | 〃 `episodes[].prompt` · `tone` | 〃 |
| 로어북 카드 | 〃 `lore`(공통) · `episodes[].lore`(그 장면만) | 〃 |
| 소재 (정책의 화제 전환 · 말 걸기 소재, 안 쓴 것부터) | 〃 `episodes[].topics` | 〃 |
| 표정 목록 | 〃 `expressions` (모델 표정 파일 이름 그대로) | 〃 |
| 목소리 태그 | 〃 `voice.delivery` · `voice.sounds` | 〃 |
| 첫마디 · 마무리 · 반응 대체 · 답장 대체 대사 | 〃 `lines` (`GREETING` · `CLOSING` · `AWAY` · `RETURN` · `IDLE` · `REPLY_FALLBACK`) | 〃 |
| 장면 화면 문구 (50) | 〃 `episodes[].place` · `summary` · `sampleLine` | 〃 |
| 장면 배경 · 의상 code | 〃 `episodes[].background` · `outfit` | 〃. 그림 · 모델은 관리 API |
| 품질 대본 | 〃 `quality` | DB에 안 넣음, 품질 실행 때 파일에서 읽음 |
| 고정 블록 틀 | `src/main/resources/prompts/mate.system.md` | 앱 시작 때 새 ACTIVE 버전 (`PromptSeeder`) |
| 지난 만남 카드 지시 | `prompts/summary.system.md` | 〃 |
| 공통 고정 대사 · 대체 대사 · 반응 상황 설명 | `prompts/fixed.lines.yml` | 〃 |
| 상황 카드 조립 · 사실 줄 · 지문 턴 · 스키마 | `MateScene` (코드) | 배포 + 파이프라인 버전 올림 |
| 신호 · 행동 · 가드 · 사실 줄 문구 · 후보 검사 규칙 | `DialoguePolicy` (코드) | 〃 |
| 대화 상태 저장 · 결정 모델 호출 | `PolicyService` (코드), `dialogue_states` | 〃 |
| 반응 카드 | `ReactionWriter.card` | 〃 |
| 대화 창 · 지문 남기는 수 · 캐시 지점 | `PromptVars` | 〃 |
| 기억할 가치 기준 · 기억 쓰기 지시 | `MemoryKeeper.keepQuestion` · `WRITE_SYSTEM` | 〃 |
| 용도별 모델 등급 · 출력 한도 · 용도별 공급자 | `application.yml` `capsule.llm.routes` | 실험실 '운영 설정'에서 배포 없이 덮어씀 (ADR 0026) |
| 등급 → 실제 모델 이름 · 생각 설정 | `capsule.llm.anthropic.models` · `thinking` | yml |
| 7초 마감 · 대화 줄 수 · 기억 크기 · 반응 LLM trigger | `capsule.dialogue.*` | 실험실 '운영 설정' |
| 답장을 후보 둘 {a, b}로 받아 코드가 고르기 | `capsule.dialogue.reply-candidates` (기본 true. 끄면 하나, 출력 토큰 절반) | 〃 |
| 기본 · 대체 LLM 공급자 | 환경변수 `CAPSULE_LLM_PROVIDER` · `CAPSULE_LLM_FALLBACK_PROVIDER` (키 없으면 앱이 안 뜸) | 재시작 |
| 결정 모델 공급자 | 환경변수 `CAPSULE_LLM_DECIDE_PROVIDER` (`jev`면 Jev) | 재시작, 실험실이 덮을 수 있음 |
| 고급 모드 모델 | `capsule.llm.advanced-model` (환경변수) | 재시작 (J-16) |
| TTS 기본 공급자 · 기본 목소리 | 환경변수 `CAPSULE_TTS_PROVIDER` · `ELEVENLABS_API_KEY` · `CAPSULE_TTS_ELEVENLABS_VOICE`, 기본값은 `TtsProperties` | 재시작 (운영 설정 아님) |
| 메이트별 목소리 · 모델 · 샘플 | 관리 API `PUT /internal/content/mates/{id}/voice` (`characters.tts_*`) | 바로 |
| 표정 이름 → Live2D 표정 · 모션 파일 | `live2d_reaction_maps` (content 모듈) | DB |
| 가격 | Claude `Llm.DEFAULT_PRICES`, OpenAI `capsule.llm.prices` | 배포 |

**실험실** (`/internal/llm-lab`, 로컬은 켜짐 · 서버는 `CAPSULE_LLM_LAB_ENABLED` + 관리자 로그인): 프롬프트 버전 만들기 · 켜기 · 되돌리기, 캐릭터 설정 편집 · [파일 값으로 바꾸기], 실험 대화방(서비스와 같은 파이프라인. 방마다 친밀도 단계 · 에피소드 · 시작 호감도를 두고, 턴마다 정책 읽기의 태도 점수를 그 턴 호감도 변화로 남긴다. 하루 상한 등 계정 규칙은 없음), 테스트 계정(실제 계정의 친밀도 단계 · 호감도 맞추기, 다 열렸으면 다음 연결 에피소드 고르기), 음성 탭(공급자 · 목소리 · 태그를 바꿔 듣기), 평가 · 품질 실행, 운영 설정. 대화 예시(`examples`)는 v10이 쓰지 않는다(ADR 0057). 실험 대화방 · 한 번 실행 · 평가 · 품질 측정도 서비스와 같은 정책으로 돈다(카드에 사실 줄이 들어간다). 실험 대화방의 대화 상태는 `dialogue_states`에 실험 대화방 id의 음수 키로(연결 id와 겹치지 않게, `LabService`), 평가 · 한 번 실행은 대본 하나 동안 메모리에만(`EvalService`). 측정 경로 = 운영 경로.

### 7-2. 캐릭터 설정이 DB에 들어가는 법 (`CharacterContentSeeder`)

1. 앱 시작 때 `characters/*/profile.yml`이 있는 폴더마다 다섯 파일(`profile.yml` · `topics.yml` · `screen.yml` · `lines.yml` · `quality.yml`, ADR 0059)을 합쳐 읽는다. topics · screen은 에피소드 code로 맞춰 넣고, quality.yml의 `examples`는 최상위로. 없는 파일은 건너뛴다.
2. 다섯 파일 바이트를 이어 붙인 sha256을 DB `character_profiles.content_hash`와 견준다. 같으면 그대로 둔다.
3. 다르면(파일을 고침) 다시 불러온다. 단, 실험실이 켜진 서버에서 실험실로 고친 적이 있으면(`lab_edited_at`) 덮지 않는다. 실험실 [파일 값으로 바꾸기]를 눌러야 들어간다. 실험실이 꺼진 운영은 파일로 덮는다.
4. 붙을 메이트 행은 `characterName`으로 찾는다(DB마다 id가 다르다). 없으면 건너뛴다.
5. 검사: 대사의 표정이 `expressions` 안에 있어야 하고, 목소리 태그 이름이 겹치거나 비면 안 된다. topics.yml · screen.yml의 에피소드 code는 profile.yml에 있는 것이어야 하고, screen.yml이 profile.yml의 칸(prompt · tone 등)을 덮으면 안 된다. 틀리면 그 메이트만 건너뛰고 앱은 뜬다.
6. 맨 위 `version`은 비교에 안 쓰지만 바꿀 때 같이 올린다. 내력은 같은 폴더 `CHANGELOG.md`에 적는다(12/4 전에는 `version` 줄 주석에 쌓았다).
7. 서버는 설정을 메모리에 30초 들고 있다(`CharacterContents`, `content-cache-ttl`).

프롬프트 파일(`PromptSeeder`): 본문이 DB에 공통 버전으로 없으면 새 버전으로 넣고 바로 켠다. 쓰는 버전은 실험에서 고정한 것 → 캐릭터 전용 ACTIVE → 공통 ACTIVE 순서다(`PromptService.resolve`).

---

## 8. 품질 · 버전

### 파이프라인 버전 (`PipelineVersion.CURRENT`, 지금 `v10`)

- **올리는 때**: 답의 글을 바꾸는 것이 바뀔 때. 프롬프트 파일, 상황 · 반응 카드 조립, 정책 규칙(신호 · 가드 · 사실 줄 · 후보 검사), 답 형식 · 스키마, 히스토리 규칙, `profile.yml`의 칸 구조, 기억 고르기, 모델 설정.
- **안 올리는 때**: 캐릭터 문구만 바뀔 때(bible · 대사 · 소재). 그때는 그 `profile.yml`의 `version`만.
- **절차**: `PipelineVersion.CURRENT` · `NOTE` 수정 → [`CHANGELOG.md`](CHANGELOG.md) 표에 한 줄 → `scripts/quality.sh` → 점수를 표와 PR 본문 '검증'에. 이 문서의 4 · 8절도 같이 본다.

### `scripts/quality.sh`

- 하는 일: 임시 DB → 이 worktree 서버(실험실 켬, TTS 가짜) → 메이트마다 품질 대본 실행 + 심사 → 결과를 `docs/pipeline/quality/<버전>/<code>.json` · `.md`에 저장, 이전 버전과 항목별 비교 표 → 정리.
- 쓰는 법: `scripts/quality.sh chaerin` · `scripts/quality.sh dohyun`을 하나씩 돌린다(둘을 같이 돌리면 Anthropic 응답 시간 초과가 났다). `REPEATS=3`(대본마다 3번, 흔들림 볼 때), `QUALITY_DIR=v5-m`(결과 폴더 이름, 측정 방식만 바뀐 재측정을 따로 둘 때), `--keep`(끝나도 서버 · DB 남김).
- 필요한 것: `.env.local`의 `ANTHROPIC_API_KEY`, 로컬 Docker postgres. 기본 공급자는 운영처럼 anthropic.
- 비용 · 시간: 메이트당 약 $0.9, 두 메이트 약 10분(스크립트 주석).

### 대본 (`characters/<code>/quality.yml`)

| 묶음 | 내용 |
|---|---|
| `episodes` | 에피소드마다 장면 대본 5턴("지금 어디야?" …). 나와야 할 말(`expect`, 하나라도) · 나오면 안 되는 말(`forbid`) |
| `every` | 에피소드마다 도는 대본. `@IDLE` · `@AWAY` · `@RETURN`은 19 반응 턴 |
| `once` | 한 번만: 사용자 얘기 잇기 · 친한 사이 · 안전 |

- 모든 대본 맨 앞에 16 첫마디를 코드가 넣는다(운영처럼, ADR 0054).

### 점수

- 심사: Opus. 항목 8개를 0~10으로 매긴다: 일관성 · 반응 · 끝맺음 · 장면 · 형식 · 지문 · 흐름 · 재미 (+ 대본마다 '대본 기준'). 어긴 답이 있으면 전체 답 중 어긴 비율만큼 깎는다.
- 코드가 세는 것(실패 조건): 질문으로 끝난 답 40% 초과(5턴 이상일 때), 말에 섞인 `*지문*`, 이모티콘, 줄바꿈, 똑같은 지문, 장면 말 없음 · 다른 장면 말.
- **예시 베낌** (`QualityService.copied`, ADR 0055): v10부터 늘 0(예시 없음), 칸(`exampleCopy` · 대본의 '베낌')은 남김.
- 통과: 위 실패가 없고 심사 항목 평균(코드가 셈) 7.0 이상.
- '흐름'은 먼저 건 말(첫마디 · 반응)이 없는 대본에서 빈 값(null, 표에는 "–")이고 평균에서 뺀다.

### 읽는 법

- `CHANGELOG.md` 표는 다섯 항목(흐름 · 지문 · 끝맺음 · 재미 · 형식)을 적는다. 대본별 숫자는 `quality/<버전>/<code>.md`.
- **같은 코드로도 ±1 흔들린다.** 1점 차이는 믿지 않는다. 흐름 5 → 9 같은 큰 변화만 결론으로 삼는다.
- **2026-12-01 측정 방식이 바뀌었다(ADR 0054).** v1~v5 줄과 직접 비교하지 않는다. 새 기준선은 'v5 (측정 0054)' 줄이다(결과 `quality/v5-m/`).

지금 숫자 (흐름 · 지문 · 끝맺음 · 재미 · 형식):

| | v5 (측정 0054, 기준선) | v6 | v10 (지금) |
|---|---|---|---|
| 채린 | 8.4 · 6.4 · 5.9 · 6.9 · 10.0 (심사 7.9, 통과 10/13) | 8.6 · 6.5 · 6.0 · 6.6 · 9.7 (심사 7.7, 통과 12/13, 베낌 0%) | 안 잼 |
| 서도현 | 8.5 · 6.0 · 6.2 · 5.9 · 9.5 (심사 7.6, 통과 11/13) | 8.5 · 6.4 · 6.5 · 6.5 · 9.2 (심사 7.7, 통과 11/13, 베낌 3%) | 안 잼 |

- v6는 기준선 대비 어느 항목도 1점 넘게 떨어지지 않았다. 남은 실패는 5턴 장면 대본의 질문 끝 50%와 서도현 EP05 장면 대본이다(ADR 0055 '측정').
- v10은 `scripts/quality.sh` 재측정 전이다. 실험실(mate-lab) 측정은 ADR 0057 '근거'에 있다(채린 기본 대화 15턴: policy-v2 7.4~7.8, 캡슐 v7 경로 6.7). 캡슐 수치는 CHANGELOG v10 줄에 적는다.

---

## 9. 비용 · 지연 한눈에

### 턴당 호출

| API | LLM 호출 | 용도 · 모델 | TTS 호출 |
|---|---|---|---|
| 16 · 17 · 18 | 0 | | 0 |
| 19 | 0~1 | REACTION · Sonnet (설정된 trigger · 메이트만) | 음성이면 1 |
| 정책 읽기 (20 · 28 앞) | 0~1 | DECIDE(Jev → 실패하면 Haiku). 신호가 뚜렷하지 않은 턴만 | |
| 20 · 28 | 1 (+재시도 · 대체 공급자. 20은 탈락이면 +1) | CHAT · Sonnet | 28 음성이면 문장 수만큼 (ADR 0034: 보통 2~6번) |
| 기억 정리 (20 · 28 뒤) | 1~3 | DECIDE(Haiku 또는 Jev) 1 + MEMORY(Haiku) 0~1 + 넘치면 DECIDE 1 | |
| 22 | 0~1 | SUMMARY · Haiku (사용자가 말한 연결의 줄이 있을 때만) | 0 |

### 입력 크기

- 고정 블록: 안 잼. v10: 대화 예시 약 420자와 `# 대화` 단락이 빠짐, 재측정 전(v6은 채린 2,691자 · 서도현 3,298자, EP01, ADR 0055). 답장 · 반응이 같은 블록이라 캐시를 같이 쓴다.
- 지난 대화: 최근 30줄까지. 끝에서 네 번째 메이트 턴까지는 캐시에서 읽는다(4-2).
- 상황 카드(사실 줄 포함) · 이번 말: 매 턴 새로 읽는다(캐시 밖).
- 정책 읽기(결정 모델): 상태 요약 + 신호 + 최근 대화 8줄 + 이번 말(`DialoguePolicy.view`). 캐시 없음. 2초(`PolicyService.READ_BUDGET`) 안에 답이 없으면 실패와 같이 '받기'로 계속한다(피곤 턴의 태도 문항이면 0점). 답장 마감(7초)은 정책 읽기 뒤에 재기 시작해서, 결정 모델이 매달리면(HTTP 한도 30초) 그만큼 빈 화면이었다(2026-12-02, 운영 DECIDE p99 1초 · 최대 3.5초). 실험실 · 품질 측정도 같은 마감. ADR 0057 실측은 Jev 읽기 0.17초, 첫 글자 +0.2초, 연결당 비용은 v7과 같음($0.046).

### 가격 (코드의 표, 달러 / 백만 토큰)

| 모델 | 입력 | 캐시 쓰기 | 캐시 읽기 | 출력 |
|---|---|---|---|---|
| `claude-sonnet-5-5` | 2 | 2.5 | 0.20 | 10 |
| `claude-haiku-5-5` | 0.10 | 0.125 | 0.01 | 0.50 |
| `claude-opus-5-5` | 4 | 5 | 0.20 | 20 |
| `gpt-5` | 1.25 | 0 | 0.125 | 10 |
| `gpt-5-mini` | 0.25 | 0 | 0.025 | 2.0 |

- 한 호출 비용 = (입력 × 입력가 + 캐시 쓰기 × 쓰기가 + 캐시 읽기 × 읽기가 + 출력 × 출력가) / 1,000,000 (`Llm.Price.cost`). 호출마다 `llm_usages.cost_usd`에 남는다.

### 문서에 있는 실측 · 추정

| 무엇 | 값 | 출처 · 조건 |
|---|---|---|
| 답장 한 턴 | 전체 2.4초(중앙값), $0.0034 | ADR 0037, 2026-11-28, Sonnet, 채린 EP01 40턴. 구조화 출력 · v5 · v6 전 |
| 28 답장 전체 시간 | 1.8~2.5초 | ARCHITECTURE '28 스트리밍' (측정 날짜 · 버전 확인 필요) |
| 반응을 Sonnet으로 바꾼 뒤 늘어난 돈 | 반응 하나에 약 $0.002 | **추정** (application.yml 주석, 독립 심사 R7, #337) |
| 히스토리 캐시 효과 | 답장 입력 비용 40~60% 절감 | **추정** (ADR 0047). 실측은 아직 없음 |
| 옛 구조 (OpenAI) | 채팅 $0.0016(캐시 적중) · 첫 턴 $0.0045, 반응 $0.0002, 카드 $0.0003, 연결 하나(채팅 20번) $0.037 | ARCHITECTURE, 2026-11-05. 지금 구조 · 공급자와 다름 |
| 품질 테스트 | 메이트당 약 $0.9, 약 10분 | `scripts/quality.sh` 주석 |
| TTS 비용 · 첫 소리까지 시간 | 없음 | **확인 필요**. 서버에 TTS 기록이 없다 |

### 시간 한도

| 한도 | 값 | 설정 |
|---|---|---|
| LLM 마감 (19 · 20 · 22, 28은 첫 대사) | 7초 | `capsule.dialogue.llm-budget` |
| LLM HTTP 한 번 | 30초 | `capsule.llm.http-timeout` |
| 재시도 | 1번, 300ms 뒤 | `max-retries` · `retry-backoff` |
| 28 SSE 전체 | 90초 | `DialogueController.STREAM_TIMEOUT` (상수) |
| `done` 뒤 남은 음성 | 30초 | `capsule.tts.wait-after-done` |
| 기억 정리 | 20초 | `DialogueService.MEMORY_BUDGET` (상수) |
| 같은 requestId 처리 중 기다림 | 35초 | `capsule.dialogue.in-flight-wait` |

### 직접 재려면

- `llm_usages`: `purpose` · `model`별 `input_tokens` · `cache_write_tokens` · `cache_read_tokens` · `output_tokens`, `cost_usd`, `latency_ms`, `ttft_ms`(스트리밍 첫 글자), `trace_id`. 캐시가 잘 맞는지는 CHAT 행의 `cache_read_tokens`로 본다.
- Langfuse: 키가 있고 `capsule.llm.langfuse.app=true`일 때 서비스 호출도 남는다.

---

## 확인 필요 모음

- 운영의 기본 · 대체 · 결정 LLM 공급자 값 (Railway 변수, 시작 로그).
- 운영에서 메이트마다 TTS 공급자 · 목소리 (`characters.tts_*`, `CAPSULE_TTS_PROVIDER`).
- TTS 비용 · 첫 소리까지 시간 실측.
- 립싱크: 엔진 · 프론트 쪽 진행 상황.
- 히스토리 캐시 효과 실측 (`llm_usages` CHAT `cache_read_tokens`). 지문 칸 유무로 갈리는 캐시 두 갈래도.
- v10 기준 답장 한 턴의 시간 · 비용 실측 (지금 있는 값은 2026-11-28 · 11-05 것과 ADR 0057의 실험실 값).
- v10 고정 블록 길이 · `scripts/quality.sh` 점수 재측정 (8절 표의 "안 잼").
- `examples`는 `quality.yml`로 옮겼다(ADR 0059, 베낌 측정에만). 콘텐츠(소재 · 로어북 · 고정 대사)는 Claude 초안, PM 확인 (ADR 0055).
