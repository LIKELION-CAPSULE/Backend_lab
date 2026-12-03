package com.capsule.dialogue.dto;

import java.util.ArrayList;
import java.util.List;

/**
 * 한 연결의 대화 상태 (파이프라인 v10, ADR 0057). 모델에는 가지 않고 코드 · 결정 모델만 읽는다. dialogue_states.state(jsonb)에 그대로 저장.
 * mate-lab policy-v2의 s.state와 같은 칸: 화제 상태 · 마지막 질문 · 그만 꺼낼 낱말 · 최근 행동 · 쓴 소재 · 상대 기분 · 꺼내 둔 얘기 · 턴 수
 */
public class PolicyState {

    /** 메이트의 마지막 질문: 답 기다림(open) · 답 받음(answered) · 넘겨짐(deflected) */
    public record Question(String text, String status) {}

    /** 상대가 꺼낸 자기 얘기 원문과 그때의 턴 */
    public record Thread(String text, int turn) {}

    public record LastMate(String line, String move) {}

    public String topicStatus = "open"; // open · answered · deflected · exhausted
    public Question lastQuestion;
    public List<String> stale = new ArrayList<>();
    public int staleTurn;
    public List<String> moves = new ArrayList<>();
    public List<String> used = new ArrayList<>();
    public int turns;
    public int beats;
    public String userMood;
    public int moodTurn = -9;
    public Thread userThread;
    public LastMate lastMate;
    public String mateDoing;
    public List<String> attitudes = new ArrayList<>(); // 최근 상대 태도 (호감도 되풀이 상한, ADR 0058)
    public boolean confided; // 고민 털어놓음 +3은 연결당 한 번
    public int resets; // 47 초기화 횟수: 초기화 전에 읽은 상태가 뒤늦게 덮어쓰지 않게 (PolicyService.save)

    public PolicyState() {}

    public Question lastQuestion() {
        return lastQuestion;
    }

    public boolean questionOpen() {
        return lastQuestion != null && "open".equals(lastQuestion.status());
    }
}
