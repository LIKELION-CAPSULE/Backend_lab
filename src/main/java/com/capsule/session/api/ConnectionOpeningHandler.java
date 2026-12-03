package com.capsule.session.api;

/**
 * 연결 시작(16) · 이어하기(17) 때 대화 쪽 자리 (ADR 0041). session은 인터페이스만 두고 dialogue 모듈이 구현한다
 * ({@link SessionClosingHandler}와 같은 뒤집기). 시작 때는 연결 행을 만든 직후 시작 트랜잭션 안에서 부른다
 */
public interface ConnectionOpeningHandler {

    /**
     * 이 연결의 장면(에피소드)을 정하고(이미 정했으면 그 장면), 그 장면에 붙은 배경 · 의상 code를 돌려준다.
     * session은 배경을 연결의 지금 배경으로 저장하고, 의상으로 메이트 모델 · 16 · 17 `outfit`을 정한다
     */
    Opening open(long connectionId, long userId, long mateId);

    /**
     * 연결 기록(22 · 23): 이 연결에 고정한 장면과 그 배경 · 의상 code. 읽기만 한다(장면을 새로 정하거나 첫마디를 남기지 않음).
     * 고정한 장면이 없으면(에피소드 없는 메이트, 장면 고정 전에 시작한 연결) {@link Opening#NONE} (2026-12-01)
     */
    Opening fixed(long connectionId, long mateId);

    /**
     * @param episode 장면 코드. 에피소드가 없는 메이트면 null
     * @param background 장면의 배경 code (content). 없으면 null = 메이트 기본 배경
     * @param outfit 장면의 의상 code (content). 없으면 null = 메이트 기본 모델
     * @param greeting 메이트 첫마디 (16 greeting.line, 2026-11-30). 그 장면의 '최초 연결 시' 미리 쓴 대사, 없으면 null
     * @param greetingEmotion 첫마디에 붙은 표정 이름 (반응표 trigger). 없으면 null = 반응표의 GREETING 표정
     * @param intro 장면 도입 나레이션 (16 intro.text, 2026-12-03). 이 사용자가 이 메이트의 이 장면으로 처음 연결할 때만, 그 밖에는 null.
     *     17 이어하기는 쓰지 않는다 (session이 ResumeResponse에 넣지 않음)
     */
    record Opening(
            String episode, String background, String outfit, String greeting, String greetingEmotion, String intro) {
        public static final Opening NONE = new Opening(null, null, null);

        /** 첫마디 없이 (2026-11-30 확장 전 모양) */
        public Opening(String episode, String background, String outfit) {
            this(episode, background, outfit, null, null, null);
        }

        /** 도입 나레이션 없이 (2026-12-03 확장 전 모양) */
        public Opening(String episode, String background, String outfit, String greeting, String greetingEmotion) {
            this(episode, background, outfit, greeting, greetingEmotion, null);
        }

        /** 첫마디를 붙인 사본 */
        public Opening withGreeting(String line, String emotion) {
            return new Opening(episode, background, outfit, line, emotion, intro);
        }

        /** 도입 나레이션을 붙인 사본 (비면 null) */
        public Opening withIntro(String text) {
            return new Opening(
                    episode,
                    background,
                    outfit,
                    greeting,
                    greetingEmotion,
                    text == null || text.isBlank() ? null : text);
        }
    }
}
