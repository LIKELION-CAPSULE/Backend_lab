# 0041 에피소드가 배경 · 의상을 정한다

> 2026-11-29 추가 (의상): 아래 '의상은 다음 단계'를 바꾼다. 의상도 배경과 같은 모양으로 둔다.
> - 에피소드에 `outfit: <code>`, 의상 목록은 content `character_outfits`(code · 이름 · 의상 그림 · 의상 모델, 관리용 API `PUT /internal/content/mates/{mateId}/outfits`로 통째로 등록). `episodes[].model` 대신 의상 code를 둔다: 모델 id는 DB마다 달라 파일에 적을 수 없다
> - 연결 시작 계약(`ConnectionOpeningHandler.open`)이 장면 · 배경 · 의상 code를 같이 돌려준다. 16 · 17 응답에 `episode` · `outfit`, 의상에 모델이 있으면 `mate`의 모델 칸이 그 모델. 17 이어하기도 같은 계약을 다시 부른다(장면 행이 있어 같은 값)
> - 50 에피소드 목록에 장면마다 `background` · `outfit`(이름 · 그림): 고르기 · 해금 화면에서 미리 보인다
> - 대가: 표정 · 반응표는 메이트 기본 모델 것을 그대로 쓴다. 의상 모델은 기본 모델과 표정 이름 · 파일 경로가 같아야 한다(같은 리그에서 옷만 바꾼 모델). 다르면 표정이 안 붙는다 → 그때 의상 모델별 반응표를 연다
> - 의상 그림만 있고 모델이 없으면(지금 채린) 화면 모델은 기본 그대로고 `outfit.imageUrl`만 내려간다

> 2026-11-29 추가 (Aliving2D 의상 교체): 의상마다 모델을 따로 만들지 않아도 된다. Aliving2D는 모델 하나 안에서 상의를 바꿔 끼운다(`py/outfit.py`: 옷 그림 → GPT로 원화에 입힘 → see-through로 상의 · 팔 · 목 파츠만 더함, `model.json outfits[{name, label, param}]`, 플레이어 `setOutfit(name)`이 0.6초 교차).
> - 규칙: Aliving2D에서 의상을 넣을 때 이름(label)을 **의상 code와 똑같이** 짓는다(예: `school_uniform`). 프론트는 16 · 17 `outfit.code`와 label이 같은 의상을 `player.outfits`에서 찾아 `setOutfit(name)`, 없으면 기본 옷(`default`). 이런 의상은 `character_outfits.model_id`를 비워 둔다(모델은 메이트 기본 모델 그대로)
> - 백엔드 코드는 그대로다(`outfit.code`가 이미 내려감). label을 code로 맞추는 이유: Aliving2D가 붙이는 name(`o1a2b3`)은 모델을 다시 만들면 바뀌고, code는 프로필 · DB에서 바뀌지 않는다
> - 버린 대안: 백엔드가 Aliving2D name을 따로 저장(`character_outfits`에 칸 추가) - 모델을 다시 만들 때마다 DB를 고쳐야 한다. 의상마다 모델 따로 - 의상마다 파이프라인 전체를 다시 돌고, 표정 · 반응표를 모델마다 맞춰야 한다
> - 대가: 이름이 한 글자라도 다르면 조용히 기본 옷이 나온다. Aliving2D 의상은 상의 · 팔 · 목만 바꾼다(캡슐은 상반신만). 스커트 · 바지는 원화 그대로

0032(배경은 대화 흐름에 따라 결정 모델이 고른다) · 0039(에피소드는 연결 단위로 고정)를 잇는다. 에피소드가 있는 메이트에서는 0032의 '답장마다 배경 고르기'를 이 문서가 바꾼다.

- 결정
  - 에피소드마다 배경 하나: `profile.yml`의 `episodes[].background`에 content 배경 `code`를 적는다(`character_profiles.episodes` jsonb라 마이그레이션 없음). 이미지 · 이름 · 기본 여부는 그대로 `character_backgrounds`(content)
  - 장면은 **연결 시작(16)** 에서 정한다. 0039는 '처음 말할 때(인사 · 첫 답장)' 정했지만, 그러면 16 응답의 배경을 정할 수 없다. session 계약 `ConnectionOpeningHandler`(session.api, dialogue가 구현)를 두고 16이 연결 행을 만든 직후 부른다: dialogue가 장면을 이 연결에 고정(`mate_connection_episodes`)하고 그 장면의 배경 code를 돌려준다. session은 그 code를 `connections.background_code`에 저장하고 16 `background`로 내려준다. 17 이어하기는 지금처럼 저장된 배경
  - 에피소드에 배경이 붙은 메이트는 답장 때 배경을 바꾸지 않는다(`BackgroundPicker` 생략). 장면이 연결 단위로 고정되므로 화면도 같이 고정한다(0039 ④)
  - 배경 등록은 관리용 API `PUT /internal/content/mates/{mateId}/backgrounds`(목록 통째로 교체, 0033). 이미지는 버킷 `live2d-model`의 `<메이트>/bg/v<번호>/`(0024)
  - 의상은 다음 단계: 의상마다 Live2D 모델이 따로 있어야 한다(Aliving2D로 의상별 모델). 모델이 준비되면 `episodes[].model`을 더하고 같은 계약이 모델도 돌려주게 한다. 그때까지 모든 에피소드가 메이트 기본 모델
- 이유
  - 에피소드의 장소 · 의상은 이미 `prompt` 글에 있다("노을 진 교실"). 화면 배경이 따로 놀면 말과 화면이 어긋난다
  - 배경은 "누구와 어디에 있나"(0032)인데, 메이트에서는 그 "어디"를 에피소드가 정한다. 결정 모델이 대화 중 다른 장면의 배경(교실 → 카페)으로 옮기면 장면 고정(0039)과 맞지 않는다
  - 16에서 정해야 시작 화면에 기본 배경이 잠깐 보였다가 바뀌는 일이 없다
  - session은 dialogue를 부를 수 없다(dialogue → session 의존). 연결 종료의 `SessionClosingHandler`와 같은 뒤집기
- 버린 대안
  - 인사(19) 때 배경을 바꿔 알리기: 16 응답은 기본 배경이라 화면이 한 번 바뀐다. 19 응답에 배경 칸도 새로 필요
  - `character_backgrounds`에 `episode_code` 칸: 에피소드(dialogue jsonb)와 배경(content 테이블)이 서로 다른 모듈에 걸쳐 묶인다. 16 시점에 장면을 정하는 문제는 그대로 남아 바꿀 곳만 늘어난다
  - 에피소드 배경으로 시작하고 결정 모델도 그대로 두기: 다른 에피소드의 배경으로 넘어갈 수 있다
  - 의상까지 한 번에: 의상별 모델이 없어 지금 붙일 게 없다. 메이트 하나에 모델 여러 개(반응표 · 표정이 모델 기준)는 바꿀 곳이 커서 모델이 생긴 뒤에
- 대가
  - 16이 dialogue 쪽 쿼리(에피소드 고정 INSERT, 설정 조회)를 한 번 더 한다(연결 시작 한 번뿐)
  - 연결을 시작만 하고 말을 안 해도 장면이 정해진다. 바로 취소(22 CANCELLED)한 연결의 장면 행은 남지만 다음 연결에는 영향이 없다
  - 배경을 고르지 않는 건 메이트 단위다: 에피소드 하나에만 배경이 있어도 그 메이트는 답장으로 배경을 바꾸지 않는다(배경 없는 에피소드는 기본 배경 그대로). 메이트의 에피소드에는 배경을 다 붙인다
  - 에피소드 배경 메이트는 0032의 '대화로 장소 옮기기'를 못 한다. 한 에피소드 안에서 시간대 · 장소를 바꾸고 싶어지면 에피소드에 배경 여러 장 + 결정 모델을 그 안으로 제한하는 식으로 연다
  - 프로필의 배경 code가 content에 없으면(등록 전) 기본 배경으로 시작한다. 등록 순서: 이미지 업로드 → 배경 API → 프로필 version 올림
