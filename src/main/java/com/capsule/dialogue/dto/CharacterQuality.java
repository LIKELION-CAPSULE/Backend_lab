package com.capsule.dialogue.dto;

import com.capsule.dialogue.dto.CharacterContent.Episode;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * characters/<code>/quality.yml의 품질 테스트 대본 (ADR 0059). DB에 넣지 않고 실험실 품질 실행이 파일에서 읽는다.
 * 에피소드가 여럿이어도 빠짐없이 보려고: every는 에피소드마다, once는 첫 에피소드에서 한 번, episodes는 그 장면만의 확인.
 *
 * @param every 에피소드마다 돌리는 대본 (말투 · 틀이 장면이 바뀌어도 같은지)
 * @param once 한 번만 돌리는 대본 (안전 · 긴 대화처럼 장면과 상관없는 것)
 * @param episodes 에피소드 코드 → 그 장면을 묻는 대본과 답에 나와야 할 말 · 나오면 안 되는 말
 */
public record CharacterQuality(List<Script> every, List<Script> once, Map<String, Scene> episodes) {

    public static final String PREFIX = "품질 ";
    public static final String SCENE = "장면";

    public CharacterQuality {
        every = every == null ? List.of() : every;
        once = once == null ? List.of() : once;
        episodes = episodes == null ? Map.of() : episodes;
    }

    /** @param stage 관계 단계 (없으면 1), facts 캐릭터가 이미 아는 사실, rubric 이 대본에서만 더 볼 기준 한 줄 */
    public record Script(String name, Integer stage, List<String> facts, List<String> turns, String rubric) {}

    /** @param expect 답 어딘가에 나와야 하는 말, forbid 한 번이라도 나오면 안 되는 말 (다른 장면이 새는지) */
    public record Scene(List<String> turns, List<String> expect, List<String> forbid) {}

    /** 돌릴 대본 하나. episode가 null이면 첫 에피소드 */
    public record Case(
            String name,
            String episode,
            int stage,
            List<String> facts,
            List<String> turns,
            String rubric,
            List<String> expect,
            List<String> forbid) {}

    /** 이 캐릭터가 돌릴 대본 전부. 장면 확인이 없는 에피소드가 있으면 실패: 에피소드를 늘리고 테스트를 빼먹지 않게 */
    public List<Case> cases(String code, List<Episode> eps) {
        List<Case> out = new ArrayList<>();
        for (Episode e : eps) {
            Scene s = episodes.get(e.code());
            if (s == null || s.turns() == null || s.turns().isEmpty())
                throw new IllegalStateException(
                        "characters/" + code + "/quality.yml episodes에 " + e.code() + " 장면 확인이 없음");
            // 그 에피소드가 열리는 친밀도 단계로 돈다: 서비스에서 그 장면을 만나는 단계 그대로 (ADR 0039)
            out.add(new Case(
                    name(code, e.code(), SCENE),
                    e.code(),
                    e.unlockAt(),
                    List.of(),
                    s.turns(),
                    null,
                    or(s.expect()),
                    or(s.forbid())));
            for (Script q : every) out.add(script(code, e.code(), e.unlockAt(), q));
        }
        for (Script q : once) out.add(script(code, null, q.stage() == null ? 1 : q.stage(), q));
        return out;
    }

    private static Case script(String code, String episode, int stage, Script q) {
        return new Case(
                name(code, episode == null ? "-" : episode, q.name()),
                episode,
                stage,
                or(q.facts()),
                q.turns(),
                q.rubric(),
                List.of(),
                List.of());
    }

    private static String name(String code, String episode, String script) {
        return PREFIX + code + "/" + episode + "/" + script;
    }

    private static List<String> or(List<String> l) {
        return l == null ? List.of() : l;
    }
}
