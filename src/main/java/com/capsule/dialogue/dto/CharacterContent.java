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
 * @param expressions 고를 수 있는 표정 (19 · 20 응답 emotion 값). 답의 표정 줄이 이 중 하나를 고른다, 밖이면 null (ADR 0044)
 * @param expressionGuide 표정 → 언제 쓰는지 (실험실 메모. 답 형식에는 이름만 나간다, ADR 0053)
 * @param lore 로어북: 대화에 키워드가 나올 때만 답장에 넣는 카드 (설정 · 그 상황에서 하는 식). 실험실이 빼고 저장하면 빈 목록
 * @param episodes 에피소드(장면). 있으면 답장이 메이트 구조로 돈다 (ADR 0037)
 * @param voice 목소리 태그 (ADR 0045). 비어 있으면 답 형식에 '목소리:' 줄이 없다
 * @param examples 대화 예시 한 벌 (ADR 0055): 상대가 꺼낸 얘기를 이 메이트가 받는 법만, 장면과 상관없다. 고정 블록 '# 말하는 예'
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
        List<Line> lines,
        Map<SignalType, ScoreRule> scores,
        Map<String, String> habits,
        List<Lore> lore,
        List<Episode> episodes,
        Voice voice,
        List<Example> examples) {

    public CharacterContent {
        lore = lore == null ? List.of() : List.copyOf(lore);
        episodes = episodes == null ? List.of() : List.copyOf(episodes);
        expressionGuide = expressionGuide == null ? Map.of() : expressionGuide;
        voice = voice == null ? Voice.NONE : voice;
        // 빈 줄은 버린다: character_profiles.samples 칸의 옛 모양({minStage, user, reply}, ADR 0042 전)이 남은 행도 깨지지 않게
        examples = examples == null
                ? List.of()
                : examples.stream()
                        .filter(e -> e != null && !blank(e.user()) && !blank(e.mate()))
                        .toList();
    }

    private static boolean blank(String s) {
        return s == null || s.isBlank();
    }

    /** 대화 예시 한 쌍: 상대의 말과 메이트의 받는 말 */
    public record Example(String user, String mate) {}

    /** 대화 예시 없는 설정 */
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
            List<Line> lines,
            Map<SignalType, ScoreRule> scores,
            Map<String, String> habits,
            List<Lore> lore,
            List<Episode> episodes,
            Voice voice) {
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
                lines,
                scores,
                habits,
                lore,
                episodes,
                voice,
                List.of());
    }

    /** 목소리 태그 없는 설정 */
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
            List<Line> lines,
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
                lines,
                scores,
                habits,
                lore,
                episodes,
                Voice.NONE);
    }

    /**
     * 목소리 태그 (ADR 0045): 메이트 답의 '목소리:' 줄이 고르는 이름 → 음성 공급자 태그(예: ElevenLabs "[whispers]").
     * 태그는 음성에만 붙고 글에는 안 나간다
     *
     * @param delivery 말투: 그 답의 모든 문장 앞에 @param sounds 소리: 첫 문장 앞에만
     */
    public record Voice(List<Tag> delivery, List<Tag> sounds) {

        public static final Voice NONE = new Voice(List.of(), List.of());

        public Voice {
            delivery = delivery == null ? List.of() : List.copyOf(delivery);
            sounds = sounds == null ? List.of() : List.copyOf(sounds);
        }

        /** @param when 언제 쓰는지 (사람이 보는 메모. 프롬프트에는 태그 이름만 나간다, ADR 0053) */
        public record Tag(String name, String tag, String when) {}

        /** 고른 태그. 없으면 빈 값 */
        public record Picked(String delivery, String sound) {
            public static final Picked NONE = new Picked("", "");
        }

        @com.fasterxml.jackson.annotation.JsonIgnore
        public boolean isEmpty() {
            return delivery.isEmpty() && sounds.isEmpty();
        }

        /** '목소리:' 줄(이름을 쉼표로) → 말투 하나 · 소리 하나. 목록 밖 이름은 버린다 */
        public Picked pick(String line) {
            if (line == null || line.isBlank()) return Picked.NONE;
            String d = "", s = "";
            for (String name : line.split("[,，·/]")) {
                String n = name.replaceAll("\\(.*?\\)", "").strip(); // 답 형식의 "속삭임(조용히)"를 따라 쓴 답
                if (d.isEmpty()) d = tag(delivery, n);
                if (s.isEmpty()) s = tag(sounds, n);
            }
            return new Picked(d, s);
        }

        /** 이름(옛 '목소리:' 줄) 또는 태그 그대로(구조화 출력, ADR 0050. 대소문자만 다를 수 있음) */
        private static String tag(List<Tag> tags, String name) {
            return tags.stream()
                    .filter(t -> t.name().equals(name) || t.tag().equalsIgnoreCase(name))
                    .map(Tag::tag)
                    .findFirst()
                    .orElse("");
        }
    }

    /** 에피소드 없는 설정 (테스트 · 실험실에서 에피소드를 비운 설정. 서비스에서는 LLM 없이 대체 대사로 답한다, ADR 0051) */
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
            List<Line> lines,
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
                lines,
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
     * @param tone 이 장면에서 상대를 대하는 법 (거리감 · 호칭). 없으면 '보통' (친밀도 단계별 stageTones는 지움, ADR 0054)
     * @param lore 이 장면에서만 걸리는 로어북 카드
     * @param topics 할 말이 없을 때 메이트가 꺼내는 소재 한 줄씩 (말 걸기 · 대화가 끊길 때 하나를 랜덤으로, ADR 0042)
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
            String tone,
            List<Lore> lore,
            List<String> topics,
            String background,
            String outfit,
            String place,
            String summary,
            String sampleLine) {
        public Episode {
            lore = lore == null ? List.of() : List.copyOf(lore);
            topics = topics == null
                    ? List.of()
                    : topics.stream().filter(t -> t != null && !t.isBlank()).toList();
        }

        public Episode(String code, String title, String prompt) {
            this(code, title, prompt, null, null, null, null, null, null, null, null, null);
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
                lines,
                scores,
                habits,
                lore,
                order,
                voice,
                examples);
    }

    /** @param minStage 이 관계 단계부터 쓰는 대사 */
    public record Line(String situation, int minStage, int sort, String text, String expression) {}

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
        List<Lore> scene = episode() == null ? List.of() : episode().lore();
        return java.util.stream.Stream.concat(lore.stream(), scene.stream())
                .filter(l -> hit(l.keys(), message))
                .limit(max)
                .toList();
    }

    /**
     * 말에 키워드가 하나라도 있는지 (로어북 · 기억 공통). 공백 · 영문 대소문자는 가리지 않는다 ("해리 포터" = "해리포터", "ai" = "AI").
     * 한 글자 키('공' · '집' · '쌤')는 낱말로 홀로 있거나 조사가 붙었을 때만: 부분 일치로는 공부 · 집중 · 준비에 다 걸렸다 (ADR 0047)
     */
    public static boolean hit(List<String> keys, String message) {
        if (message == null || message.isBlank() || keys == null) return false;
        String said = message.replaceAll("\\s", "").toLowerCase();
        String raw = message.toLowerCase();
        return keys.stream().anyMatch(k -> {
            String key = k == null ? "" : k.replaceAll("\\s", "").toLowerCase();
            if (key.isEmpty()) return false;
            if (key.length() >= 2) return said.contains(key);
            return SINGLE.computeIfAbsent(key, CharacterContent::single)
                    .matcher(raw)
                    .find();
        });
    }

    private static final java.util.concurrent.ConcurrentHashMap<String, java.util.regex.Pattern> SINGLE =
            new java.util.concurrent.ConcurrentHashMap<>();

    /** 한 글자 키: 앞뒤가 글자가 아니거나(홀로 선 낱말) 흔한 조사가 바로 붙은 꼴 ("공 날아" · "집에" · "쌤이" · "비 와") */
    private static java.util.regex.Pattern single(String ch) {
        return java.util.regex.Pattern.compile("(?<!\\p{L})" + java.util.regex.Pattern.quote(ch)
                + "(?:이랑|에서|으로|한테|인데|이야|이지|이네|이요|까지|부터|처럼|보다|이|가|은|는|을|를|도|에|로|랑|하고|야|만)?(?!\\p{L})");
    }

    /** 상대를 대하는 법: 지금 장면의 tone (ADR 0040). 없으면 null (부르는 쪽이 '보통'으로) */
    public String tone() {
        return episode() != null
                        && episode().tone() != null
                        && !episode().tone().isBlank()
                ? episode().tone().strip()
                : null;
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

    /** 답 형식의 표정 보기: 표정 목록 순서대로 이름 → 언제 쓰는지 (설명이 없으면 이름) */
    public Map<String, String> expressionChoices() {
        Map<String, String> choices = new java.util.LinkedHashMap<>();
        for (String e : expressions) choices.put(e, expressionGuide.getOrDefault(e, e));
        return choices;
    }
}
