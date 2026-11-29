package com.capsule.dialogue.dto;

import com.capsule.dialogue.config.DialogueProperties.ScoreRule;
import com.capsule.relation.api.RelationTypes.SignalType;
import java.util.List;
import java.util.Map;

/**
 * 캐릭터 한 명의 대사 설정 전체 (DB: character_profiles · character_*, ADR 0022 결정 15).
 * 답장 · 상태 반응(결정 19) · 상황 대사 · 점수표가 이것만 보고 돈다: 캐릭터를 더해도 코드는 바뀌지 않는다.
 * 실험실 API가 이 모양 그대로 JSON으로 읽고 쓴다.
 *
 * @param version 불러온 profile.yml의 version. 파일 쪽이 더 높으면 앱 시작 때 다시 불러온다 (실험실 저장은 바꾸지 않음)
 * @param bible 공통 페르소나 (누구 · 지금 상황 · 성격 · 말하는 법)
 * @param expressions 고를 수 있는 표정 (19 · 20 응답 emotion 값). 대사를 다 만든 뒤 결정 모델이 이 중 하나를 고른다 (ADR 0028)
 * @param expressionGuide 표정 → 언제 쓰는지 (결정 모델 보기 설명). 없으면 이름만 보기로
 * @param stageTones 관계 단계 → 그 단계의 관계 설명 (거리감 · 호칭 · 챙김 수위). 지금 에피소드에 tone이 있으면 그쪽이 이긴다
 * @param samples 관계 단계별 말투 샘플 (ADR 0022 결정 19)
 * @param lore 로어북: 대화에 키워드가 나올 때만 답장에 넣는 카드 (설정 · 그 상황에서 하는 식). 실험실이 빼고 저장하면 빈 목록
 * @param episodes 에피소드(장면). 있으면 답장이 메이트 구조로 돈다 (ADR 0037)
 * @param mate 메이트가 먼저 꺼내는 얘기 (공통 말할거리 · 이어지는 이야기, ADR 0040)
 */
public record CharacterContent(
        long characterId,
        String code,
        int version,
        String speaker,
        String bible,
        String rules,
        String safety,
        List<String> expressions,
        Map<String, String> expressionGuide,
        Map<Integer, String> stageTones,
        String studyStyle,
        String breakStyle,
        List<Line> lines,
        List<Sample> samples,
        Map<SignalType, ScoreRule> scores,
        Map<String, String> habits,
        List<Lore> lore,
        List<Episode> episodes,
        Mate mate) {

    public CharacterContent {
        lore = lore == null ? List.of() : List.copyOf(lore);
        episodes = episodes == null ? List.of() : List.copyOf(episodes);
        expressionGuide = expressionGuide == null ? Map.of() : expressionGuide;
        mate = mate == null ? Mate.EMPTY : mate;
    }

    /** 말할거리 없이 */
    public CharacterContent(
            long characterId,
            String code,
            int version,
            String speaker,
            String bible,
            String rules,
            String safety,
            List<String> expressions,
            Map<String, String> expressionGuide,
            Map<Integer, String> stageTones,
            String studyStyle,
            String breakStyle,
            List<Line> lines,
            List<Sample> samples,
            Map<SignalType, ScoreRule> scores,
            Map<String, String> habits,
            List<Lore> lore,
            List<Episode> episodes) {
        this(
                characterId,
                code,
                version,
                speaker,
                bible,
                rules,
                safety,
                expressions,
                expressionGuide,
                stageTones,
                studyStyle,
                breakStyle,
                lines,
                samples,
                scores,
                habits,
                lore,
                episodes,
                null);
    }

    /** 에피소드 없는 설정 (테스트 · 실험실에서 에피소드를 비운 설정. 서비스에서는 공통 프롬프트로 답한다) */
    public CharacterContent(
            long characterId,
            String code,
            int version,
            String speaker,
            String bible,
            String rules,
            String safety,
            List<String> expressions,
            Map<String, String> expressionGuide,
            Map<Integer, String> stageTones,
            String studyStyle,
            String breakStyle,
            List<Line> lines,
            List<Sample> samples,
            Map<SignalType, ScoreRule> scores,
            Map<String, String> habits,
            List<Lore> lore) {
        this(
                characterId,
                code,
                version,
                speaker,
                bible,
                rules,
                safety,
                expressions,
                expressionGuide,
                stageTones,
                studyStyle,
                breakStyle,
                lines,
                samples,
                scores,
                habits,
                lore,
                List.of());
    }

    /**
     * 에피소드: 지금 어디서 어떤 장면인지 (ADR 0037). 정체성(bible)과 따로 둬서 에피소드를 바꿔도 같은 사람이다.
     * 장면에 딸린 것은 전부 여기에 둔다 (ADR 0040): 에피소드 하나를 더해도 코드 · 다른 칸은 바뀌지 않는다
     *
     * @param prompt 답장 고정 블록의 '지금 장면'에 그대로 들어가는 글
     * @param unlockStage 이 친밀도 단계부터 열린다 (없으면 1, ADR 0039)
     * @param samples 이 장면에서만 섞는 말투 예시 (PM 에피소드 시트의 대사 예시). user 칸은 상황 이름
     * @param tone 이 장면에서 상대를 대하는 법 (거리감 · 호칭). 없으면 친밀도 단계의 stageTones
     * @param lore 이 장면에서만 걸리는 로어북 카드
     * @param talks 이 장면에서 메이트가 먼저 꺼내는 얘기
     * @param dialogues 이 장면의 대화 예시 (여러 턴을 글 한 덩어리로). 턴마다 하나를 뽑아 보여 준다
     * @param background 이 장면의 화면 배경 (content 배경 code). 있으면 이 배경으로 시작하고 답장으로 바꾸지 않는다 (ADR 0041)
     * @param outfit 이 장면의 의상 (content 의상 code). 의상에 모델이 있으면 연결 시작 때 메이트 모델이 그 모델 (ADR 0041)
     * @param place 화면에 보이는 장소 이름 (50, 프롬프트에는 안 들어감)
     * @param summary 화면에 보이는 한 줄 소개 (50)
     * @param sampleLine 화면에 보이는 대사 예시 한 줄 (50)
     */
    public record Episode(
            String code,
            String title,
            String prompt,
            Integer unlockStage,
            List<Sample> samples,
            String tone,
            List<Lore> lore,
            List<Talk> talks,
            List<String> dialogues,
            String background,
            String outfit,
            String place,
            String summary,
            String sampleLine) {
        public Episode {
            samples = samples == null ? List.of() : List.copyOf(samples);
            lore = lore == null ? List.of() : List.copyOf(lore);
            talks = talks == null ? List.of() : List.copyOf(talks);
            dialogues = dialogues == null ? List.of() : List.copyOf(dialogues);
        }

        public Episode(String code, String title, String prompt) {
            this(code, title, prompt, null, null, null, null, null, null, null, null, null, null, null);
        }

        public int unlockAt() {
            return unlockStage == null ? 1 : unlockStage;
        }
    }

    /** 지금 장면: 맨 앞 에피소드 (at · 연결마다 고르는 건 episodeFor). 에피소드가 없으면 null */
    public Episode episode() {
        return episodes.isEmpty() ? null : episodes.getFirst();
    }

    /** 이 친밀도 단계에서 열린 에피소드 (파일 순서) */
    public List<Episode> unlocked(int stage) {
        return episodes.stream().filter(e -> e.unlockAt() <= stage).toList();
    }

    /** 에피소드가 다 열렸는지. 그 뒤로는 사용자가 장면을 고른다 (E-1, 2026-11-28) */
    public boolean allUnlocked(int stage) {
        return !episodes.isEmpty() && unlocked(stage).size() == episodes.size();
    }

    /**
     * 이번 연결의 장면 코드: 다 열렸고 고른 게 있으면 그것, 아니면 열린 것 중 마지막(가장 최근에 열린 장면).
     * 친밀도는 연결이 끝날 때만 오르니 한 연결 안에서는 바뀌지 않는다 (E-4). 에피소드가 없으면 null
     */
    public String episodeFor(int stage, String chosen) {
        List<Episode> open = unlocked(stage);
        if (open.isEmpty())
            return episodes.isEmpty() ? null : episodes.getFirst().code();
        if (chosen != null
                && allUnlocked(stage)
                && open.stream().anyMatch(e -> e.code().equals(chosen))) return chosen;
        return open.getLast().code();
    }

    /** 그 코드의 에피소드. 없는 코드면 빈 값 */
    public java.util.Optional<Episode> episodeOf(String episodeCode) {
        return episodes.stream().filter(e -> e.code().equals(episodeCode)).findFirst();
    }

    /** 그 에피소드의 화면 배경 code (ADR 0041). 없는 코드거나 배경이 안 붙었으면 null */
    public String backgroundOf(String episodeCode) {
        return episodeOf(episodeCode).map(Episode::background).orElse(null);
    }

    /** 에피소드가 배경을 정하는 메이트인지: 그러면 답장으로 배경을 바꾸지 않는다 (ADR 0041) */
    public boolean episodeBackgrounds() {
        return episodes.stream().anyMatch(e -> e.background() != null);
    }

    /** 그 에피소드를 지금 장면으로 둔 사본. 코드가 null이거나 없는 값이면 그대로 */
    public CharacterContent at(String episodeCode) {
        List<Episode> order = new java.util.ArrayList<>(episodes);
        order.sort(java.util.Comparator.comparing(e -> !e.code().equals(episodeCode))); // 고른 것만 맨 앞, 나머지 순서는 그대로
        return order.equals(episodes) ? this : copy(version, order);
    }

    public static final String MINOR = "MINOR";
    public static final String NO_OPENING = "NO_OPENING";
    public static final String ONCE_PER_SESSION = "ONCE_PER_SESSION";

    /** 에피소드만 바꾼 사본 */
    public CharacterContent withEpisodes(List<Episode> e) {
        return copy(version, e);
    }

    /** 버전만 바꾼 사본 */
    public CharacterContent withVersion(int v) {
        return copy(v, episodes);
    }

    private CharacterContent copy(int v, List<Episode> order) {
        return new CharacterContent(
                characterId,
                code,
                v,
                speaker,
                bible,
                rules,
                safety,
                expressions,
                expressionGuide,
                stageTones,
                studyStyle,
                breakStyle,
                lines,
                samples,
                scores,
                habits,
                lore,
                order,
                mate);
    }

    /**
     * 말할거리 (ADR 0040): 메이트가 먼저 꺼내는 얘기. 사용자가 말할 소재가 없어 묻고 답하기만 이어지던 것을 내용으로 푼다.
     * 화면이 안 바뀌어도 성립하는 것만 쓴다 (말로만 · 화면 밖 소리 · 열린 표정). 이어지는 이야기의 한 대목도 같은 모양이다
     *
     * @param line 꺼내는 결 예시 (그대로 말하지 않는다). 없으면 제목 · 뒷얘기만 보고 모델이
     * @param notes 메이트가 아는 뒷얘기 (이어질 때 쓸 것)
     * @param fromStage 이 친밀도 단계부터 (없으면 1)
     */
    public record Talk(String title, String line, String notes, Integer fromStage) {
        public int from() {
            return fromStage == null ? 1 : fromStage;
        }
    }

    /**
     * 메이트가 먼저 꺼내는 얘기 중 장면에 묶이지 않는 것 (character_profiles.mate). 장면의 것은 Episode.talks
     *
     * @param talks 어느 장면에서나 꺼낼 수 있는 말할거리
     * @param story 연결을 넘어 이어지는 메이트 쪽 이야기 (순서대로). 대화한 날마다 한 대목씩 나아간다
     */
    public record Mate(List<Talk> talks, List<Talk> story) {
        public static final Mate EMPTY = new Mate(List.of(), List.of());

        public Mate {
            talks = talks == null ? List.of() : List.copyOf(talks);
            story = story == null ? List.of() : List.copyOf(story);
        }
    }

    /** @param minStage 이 관계 단계부터 쓰는 대사 */
    public record Line(String situation, int minStage, int sort, String text, String expression) {}

    /** 말투 샘플 한 쌍. @param minStage 이 관계 단계부터 */
    public record Sample(int minStage, String user, String reply) {}

    /**
     * 로어북 카드 한 장: 설정(딸기우유)도, 그 상황에서 하는 식(AI냐고 물으면)도 같은 모양이다.
     * 늘 지킬 것만 rules에 두고 그 상황에만 필요한 것은 카드로 뺀다 (ADR 0040)
     *
     * @param keys 대화에 이 중 하나가 들어 있으면(띄어쓰기 무시) 넣는다
     */
    public record Lore(String title, List<String> keys, String text) {
        public Lore {
            // 실험실 저장 · yml 실수로 keys가 비어도 매 턴 부르는 loreFor가 터지지 않게
            keys = keys == null
                    ? List.of()
                    : keys.stream().filter(k -> k != null && !k.isBlank()).toList();
        }
    }

    /**
     * 이 말에 걸린 카드: 캐릭터 카드 → 지금 장면 카드, 파일 순서대로 최대 max장 (놓치면 안 되는 카드를 파일 위쪽에 둔다).
     * 공백 · 영문 대소문자는 가리지 않는다 ("해리 포터" = "해리포터", "ai" = "AI")
     */
    public List<Lore> loreFor(String message, int max) {
        if (message == null || message.isBlank()) return List.of();
        String said = message.replaceAll("\\s", "").toLowerCase();
        List<Lore> scene = episode() == null ? List.of() : episode().lore();
        return java.util.stream.Stream.concat(lore.stream(), scene.stream())
                .filter(l -> l.keys().stream()
                        .anyMatch(k -> said.contains(k.replaceAll("\\s", "").toLowerCase())))
                .limit(max)
                .toList();
    }

    /** 이 단계의 말투 샘플: 지금 단계 이하 중 가장 높은 min_stage 묶음 (대사와 같은 규칙) */
    public List<Sample> samplesFor(int stage) {
        int best = samples.stream()
                .filter(s -> s.minStage() <= stage)
                .mapToInt(Sample::minStage)
                .max()
                .orElse(0);
        return samples.stream().filter(s -> s.minStage() == best).toList();
    }

    /** 상대를 대하는 법: 지금 장면에 tone이 있으면 그것(ADR 0040), 없으면 지금 단계 이하 중 가장 높은 단계의 stageTones */
    public String toneFor(int stage) {
        if (episode() != null && episode().tone() != null && !episode().tone().isBlank())
            return episode().tone().strip();
        String best = null;
        int bestStage = 0;
        for (var e : stageTones.entrySet()) {
            if (e.getKey() <= stage && e.getKey() > bestStage) {
                best = e.getValue();
                bestStage = e.getKey();
            }
        }
        return best;
    }

    /** 이 상황 · 단계에서 쓸 대사 (순서대로). 지금 단계 이하 중 가장 높은 min_stage 묶음 */
    public List<Line> linesFor(String situation, int stage) {
        int best = lines.stream()
                .filter(l -> l.situation().equals(situation) && l.minStage() <= stage)
                .mapToInt(Line::minStage)
                .max()
                .orElse(0);
        return lines.stream()
                .filter(l -> l.situation().equals(situation) && l.minStage() == best)
                .sorted(java.util.Comparator.comparingInt(Line::sort))
                .toList();
    }

    /** 결정 모델 보기: 표정 목록 순서대로 이름 → 언제 쓰는지 (설명이 없으면 이름) */
    public Map<String, String> expressionChoices() {
        Map<String, String> choices = new java.util.LinkedHashMap<>();
        for (String e : expressions) choices.put(e, expressionGuide.getOrDefault(e, e));
        return choices;
    }
}
