package com.capsule.session.api;

/**
 * 연결 시작(16) 때 대화 쪽 자리 (ADR 0041). session은 인터페이스만 두고 dialogue 모듈이 구현한다 ({@link SessionClosingHandler}와 같은 뒤집기).
 * 연결 행을 만든 직후 시작 트랜잭션 안에서 부른다
 */
public interface ConnectionOpeningHandler {

    /**
     * 이 연결의 장면(에피소드)을 정하고, 그 장면에 붙은 배경 code를 돌려준다. 에피소드 · 배경이 없는 메이트면 null (메이트 기본 배경).
     * session은 받은 code를 연결의 지금 배경으로 저장한다
     */
    String open(long connectionId, long userId, long mateId);
}
