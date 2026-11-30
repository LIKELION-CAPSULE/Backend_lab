# 0051 옛 대화 경로 삭제: 베타는 메이트만 쓴다

12/1 베타는 메이트(채린 · 서도현, 에피소드가 있는 캐릭터)만 쓴다. 그 운영 경로에서 돌지 않는 옛 구조를 지운다. 0047 '미룬 것'에 적어 둔 "옛 경로 300줄 삭제 · 마감 처리 4벌 · 대체 대사 2벌"의 첫 PR이다. 새 프롬프트 문구 · 규칙은 더하지 않았다: 삭제 · 단순화만.

- 결정 (무엇을 지웠나)
  - **답장 파이프라인은 `SceneChatPipeline` 하나.** 공통 프롬프트 `SimpleChatPipeline`(`chat.system` · `chat.context`), 운영 설정 `chat-pipeline`, `DialogueService`가 이름으로 파이프라인을 고르던 코드를 지웠다. 에피소드 설정이 없는 캐릭터는 파이프라인이 예외를 던져 **LLM 없이 대체 대사**(`REPLY_FALLBACK` 미리 쓴 대사 → 없으면 `fixed.lines` `fallbacks.reply`, `fallback: true`)로 답하고 WARN 로그를 남긴다
  - **답장 전 결정 모델 `FactPicker`**(아는 사실 하나 고르기, `fact-pick-wait`)와 `ChatInput.facts`를 지웠다. 메이트는 0037부터 코드가 키워드로 고른다(`notes`)
  - **말의 종류 · 점수**: `ChatReplier`(결정 모델 판정) · `ChatScorer` · `ChatOutcome.signal` · `chat_messages.signal` 쓰기(`markSignal`) · 설정 `chat-scores` · `chat-repeat-*` · `severe-min-confidence`를 지웠다. `ChatReplier`에 남던 마감 기다림은 `DialogueService.withinBudget`이 이미 하던 일이라 합쳤다. `relationCommands.applyChatScore(…, ChatScore.none())`은 그대로 부른다: 친밀도의 '그날 대화 턴 +1'과 잠금 순서(연결 → relation → 대화)에 필요하고 relation 계약은 이 PR 범위 밖
  - **배경 고르기 `BackgroundPicker`**(답장마다 결정 모델, 0032)를 지웠다. 배경은 연결 시작(16)에서 정한 장면 배경으로 고정(0041). 20 응답 `background`는 프론트 계약이라 칸은 두고 늘 null
  - **설정 없는 캐릭터의 반응 경로**: `reaction.system` 공통 프롬프트 · 공통 감정 후보 `emotions` · JSON 답 파서(`ReactionWriter.parse`) · `PromptVars.emotion` · `FixedLines.examples`를 지웠다. `ReactionWriter.usesLlm`은 설정의 trigger이고 메이트 설정이 있는 캐릭터일 때만 참이다. 설정 없는 캐릭터는 미리 쓴 대사(`fallback: false`)
  - **LLM 완료 대사 `ClosingWriter.closingLine`**(`closing.system`)을 지웠다. 마무리 한마디는 미리 쓴 CLOSING 줄(사용자 단위로 순서대로), 없으면 `fixed.lines` `fallbacks.closing`. `ClosingWriter`는 흐름 카드(`recap`)만 남는다
  - **설정 `reply-min-sentences` · `reply-max-sentences`**(에피소드 없는 캐릭터의 답 길이)를 지웠다. 메이트 답 길이는 답 형식 문구가 정한다(0042)
  - 실험실: 대화방 · 평가 실행의 `pipeline`은 비우거나 `SCENE`만 받는다(`SIMPLE`은 400 `UNKNOWN_PIPELINE`). 한 번 실행(playground)의 `closing` 종류는 없어졌다(400 `UNKNOWN_KIND`). 턴 결과의 `affinity` · `signal`은 늘 null
- 이유
  - 메이트만 쓰는 베타에서 옛 경로는 돌지 않는데 코드 · 설정 · 프롬프트 · 테스트가 두 벌씩 남아 있었다(파이프라인 2, 반응 프롬프트 2, 결정 호출 3, 마감 처리 4벌, 대체 대사 2벌). 메이트 쪽을 고칠 때마다 옛 쪽 테스트를 같이 맞춰야 했고(`DialogueTest`는 설정 없는 캐릭터 기준이었다), 운영 설정 화면에 쓰이지 않는 칸이 10개 가까이 보였다
  - 사용자 지시: "과거의 유물 쓸데없는 구조는 다 치워라. 제약 쌓는 구조로 만들지 마라." 옛 경로를 살려 두면 새 캐릭터가 생길 때 어느 경로로 가는지가 설정 데이터(에피소드 유무)에 숨어 있어 사고가 난다. 지금은 "에피소드가 없으면 LLM을 부르지 않는다"로 한 줄이다
  - 지운 코드 약 1,000줄(옛 클래스 5개 460줄 · 프롬프트 4개 · 테스트 2개 · 서비스 안 분기). `DialogueService`는 1,010줄 → 약 940줄
- 남긴 것과 이유
  - `ChatPipeline` 인터페이스(구현 하나) · `SceneChatPipeline.length()`(답 길이 문장 수, 부르는 곳 없음) · 옛 JSON 답 처리(`replyJson` · `replyText` · `spoken`) · `MateScene` · `ReplyStream` · `LlmGateway` · `client/*` · `prompts/mate.system.md`: 다른 세션이 구조화 출력으로 고치는 중이라 손대지 않았다. `SceneChatPipeline`은 `SimpleChatPipeline` 주입 필드와 그 분기 두 군데만 바꿨다. 다음 PR에서 인터페이스를 없애고 `length()` · JSON 파서를 정리한다
  - `LlmPurpose.CLOSING`: 부르는 곳이 없지만 `llm_usages.purpose` CHECK와 실험실에 저장된 운영 설정 `routes`(용도 전부가 있어야 통과)가 이 값을 알아서, 지우면 저장된 설정 전체가 yml 값으로 돌아간다. 운영 배포 뒤 CHECK · 설정과 같이 지운다
  - `DialogueProperties.ScoreRule` · `CharacterContent.scores` · `character_scores` · `character_habits` · `habits` 칸: 점수를 매기는 코드는 없지만 시더 · 리포지토리 · 실험실 캐릭터 편집기(0e 파일)가 읽고 쓴다. 0047 '미룬 것'대로 다음 정리 때 테이블과 함께
  - `chat_messages.signal` 컬럼 · `character_profiles.study_style` · `break_style`: 컬럼은 두고 주석만 "안 씀". 공용 개발 DB는 머지 때 옛 서버가 아직 돌아서 같은 PR에서 지우지 않는다(0042와 같은 이유). `prompt_versions`의 옛 키 행(`chat.system` 등)도 읽지 않고 둔다
  - `signal-min-confidence` · `signal-context-lines`: 기억 정리(`MemoryKeeper`)가 아직 쓴다. 이름은 옛것이지만 운영 설정 저장값과 실험실 화면이 그 이름을 알아서 그대로
  - `relation`의 호감도 코드(`AffinityPolicy.chatDelta` 등)와 20 · 28 응답 `affinity`: relation 계약 변경은 범위 밖. 점수는 늘 0으로 들어간다
- 테스트 · 실험실
  - `DialogueTest` · `DialogueModeSafetyTest`는 메이트 경로로 바꿨다(채린 설정을 파일에서 바로 줌). 공통 고정 대사 · 설정 없는 캐릭터의 대체 대사는 `noProfile()`로 따로 본다. Fake 공급자의 답 앞부분이 상황 카드 머리라 꼬리만 확인한다
  - 실험실 운영 설정 저장은 깨지지 않는다: 화면은 서버가 준 칸(`RuntimeSettings.view`)만 그려 보내고, DB에 남은 옛 칸(`chatPipeline` 등)은 다시 읽을 때 WARN 한 번 남기고 무시한다(`RuntimeSettings.apply`). 다시 저장하면 사라진다
- 되살리려면: 이 PR 직전 커밋의 `git show`로 `SimpleChatPipeline` · `ChatReplier` · `ChatScorer` · `FactPicker` · `BackgroundPicker` · `prompts/chat.*` · `reaction.system.md` · `closing.system.md`를 꺼낸다. 설계 근거는 0022(결정 10 · 14 · 16 · 18 · 19) · 0028 · 0032에 남아 있다
