package com.capsule.dialogue.service;

import com.capsule.common.settings.RuntimeSettings;
import com.capsule.common.time.ClockConfig;
import com.capsule.content.api.ContentTypes.CharacterInfo;
import com.capsule.dialogue.client.Decider;
import com.capsule.dialogue.client.Decider.Decision;
import com.capsule.dialogue.client.Llm;
import com.capsule.dialogue.client.LlmGateway;
import com.capsule.dialogue.client.LlmJson;
import com.capsule.dialogue.config.DialogueProperties;
import com.capsule.dialogue.domain.CharacterMemory;
import com.capsule.dialogue.domain.ChatMessage;
import com.capsule.dialogue.dto.ChatInput;
import com.capsule.dialogue.dto.ChatLine;
import com.capsule.dialogue.dto.LlmContext;
import com.capsule.dialogue.dto.LlmPurpose;
import com.capsule.dialogue.repository.CharacterMemoryRepository;
import com.capsule.dialogue.repository.ChatMessageRepository;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;

/**
 * 캐릭터가 사용자에 대해 아는 사실 (기억 ①, ADR 0022). Mem0처럼 매 턴 결정 모델이 무시 · 추가 · 고치기 · 지우기 중 하나를 고르고,
 * 추가 · 고치기면 LLM이 한 줄로 쓴다. 최대 개수를 넘으면 결정 모델이 가장 덜 중요한 하나를 골라 버린다.
 * 답장을 늦추지 않게 답장을 저장한 뒤에 돈다. 실패하면 이번 턴은 기억하지 않을 뿐이다.
 */
@Component
@RequiredArgsConstructor
public class MemoryKeeper {

    private static final Logger log = LoggerFactory.getLogger(MemoryKeeper.class);
    private static final String KEEP = "memory";
    private static final String DROP = "drop";
    private static final String NOOP = "NOOP";
    private static final String ADD = "ADD";
    /** 설정이 아니라 상수: DB CHECK character_memories.content 1~80자 (V20261104_204409). 프롬프트는 40자 이내로 쓰게 한다 */
    private static final int MAX_LENGTH = 80;

    /** 결정 모델 판단과 상관없이 저장하지 않는다: 전화번호 · 주민번호 · 계좌 · 카드처럼 긴 숫자 */
    private static final Pattern PRIVATE = Pattern.compile("(\\d{2,4}-\\d{3,4}-\\d{4}|\\d{6}-?\\d{7}|\\d{10,})");

    private static final String WRITE_SYSTEM = """
            너는 캐릭터 {name이/가} 사용자에 대해 기억할 것을 적는다. 오늘은 {today}다.
            - <사용자의 말>에 나온 사실만 쓴다. 추측하지 않는다.
            - content: 40자 이내 한 줄. 주어는 '사용자'. 날짜가 나오면 날짜를 넣는다 ("다음 주"는 날짜로 바꾼다).
            - <고칠 기억>이 있으면 그 내용에 새 내용을 합쳐 다시 쓴다.
            - kind: PROFILE = 늘 알고 있어야 하는 것 (불러 달라는 이름, 하는 일, 오래 가는 취향).
              EVENT = 있었던 일, 그때의 고민, 좋아하는 것 하나하나 (그 얘기가 다시 나올 때 떠올리면 되는 것).
              THREAD = 아직 끝나지 않은 이야기 (면접 · 약속 · 결과를 기다리는 일. 다음에 만나면 어떻게 됐는지 물어볼 것).
            - keywords: 사용자가 이 얘기를 다시 꺼낼 때 쓸 법한 낱말 3~6개 (비슷한 말 · 줄임말 포함, 두 글자 이상).
            - importance: 1(사소) · 2(보통) · 3(잊으면 서운할 것).
            - JSON 한 줄만 출력한다: {"kind": "EVENT", "content": "…", "keywords": ["…"], "importance": 2}""";

    /** 기록 담당이 쓴 기억 한 줄 */
    public record Written(String kind, String content, String keywords, int importance) {}

    private final Decider decider;
    private final LlmGateway llm;
    private final CharacterMemoryRepository memories;
    private final ChatMessageRepository messages;
    private final RuntimeSettings<DialogueProperties> props;
    private final Clock clock;

    /** 하다 만 이야기를 첫 대화에 묻는 기간 (마지막으로 갱신된 뒤) */
    // TODO(judgment): J-13 기간. 임시 7일
    static final java.time.Duration THREAD_FRESH = java.time.Duration.ofDays(7);

    /** 답장 프롬프트에 넣을 사실 (오래된 것부터) */
    public List<String> facts(long userId, long characterId) {
        return memories.findByUserIdAndCharacterIdOrderById(userId, characterId).stream()
                .map(CharacterMemory::getContent)
                .toList();
    }

    private static final String REFLECT_SYSTEM = """
            너는 캐릭터 {name이다}. 이번 대화에서 {nickname}에 대해 새로 알게 된 것들을 보고, 이 사람이 어떤 사람인지 한 줄로 적는다.
            적힌 것에서만 끌어내고 추측하지 않는다. 40자 이내, 주어는 '사용자'. JSON 한 줄: {"content": "…"}""";

    /** 회고 행의 표식 (keywords 칸). PROFILE은 늘 카드에 들어가고 키워드로 찾지 않으니 여기에 둔다 */
    static final String REFLECTION = "회고";

    /**
     * 회고 (v10, ADR 0057 · Generative Agents의 reflection): 이번 연결(since 이후)에 새로 생긴 기억이 2개 이상이면 그것들에서 윗줄 하나를
     * PROFILE 기억으로. 사용자 · 메이트당 한 행만 두고 갈아쓴다 (상한 밖에서 쌓이지 않게). 연결당 한 번, 실패하면 그만 (연결 끊기는 그대로)
     */
    public void reflect(CharacterInfo character, long userId, String nickname, Instant since, LlmContext ctx) {
        try {
            List<CharacterMemory> all = memories.findByUserIdAndCharacterIdOrderById(userId, character.id());
            List<CharacterMemory> fresh = all.stream()
                    .filter(m -> !m.getCreatedAt().isBefore(since) && !REFLECTION.equals(m.getKeywords()))
                    .toList();
            if (fresh.size() < 2) return;
            String system = REFLECT_SYSTEM
                    .replace("{name이다}", PromptVars.josa(character.name(), "이다", "다"))
                    .replace("{nickname}", PromptVars.name(nickname));
            String input = "<새로 알게 된 것>\n- "
                    + fresh.stream()
                            .map(CharacterMemory::getContent)
                            .collect(java.util.stream.Collectors.joining("\n- "))
                    + "\n</새로 알게 된 것>";
            Llm.Result r = llm.complete(
                    LlmPurpose.MEMORY,
                    List.of(new Llm.SystemBlock(system, false)),
                    List.of(new Llm.ChatTurn("user", input)),
                    ctx,
                    null);
            Written w = written(r.text());
            Instant now = Instant.now(clock);
            CharacterMemory row = all.stream()
                    .filter(m -> REFLECTION.equals(m.getKeywords()))
                    .findFirst()
                    .orElse(null);
            if (row != null) {
                row.rewrite(w.content(), null, now);
                memories.save(row);
            } else {
                memories.save(new CharacterMemory(userId, character.id(), w.content(), null, now)
                        .tagged(CharacterMemory.PROFILE, REFLECTION, 3));
            }
            log.debug("회고 저장: {}", w.content()); // 사용자에 대한 요약이라 운영 로그에 남기지 않는다 (log-content false와 같게)
        } catch (RuntimeException e) {
            log.warn("회고 실패 (연결 끊기는 그대로)", e);
        }
    }

    /** 대화 한 턴 뒤 (답장 저장 후) */
    public void afterTurn(
            CharacterInfo character,
            long userId,
            UUID requestId,
            String userMessage,
            List<ChatLine> recent,
            LlmContext ctx) {
        try {
            keep(character, userId, requestId, userMessage, recent, ctx);
        } catch (RuntimeException e) {
            log.warn("기억 정리 실패, 이번 턴은 기억하지 않음: {}", e.toString());
        }
    }

    private void keep(
            CharacterInfo character,
            long userId,
            UUID requestId,
            String userMessage,
            List<ChatLine> recent,
            LlmContext ctx) {
        if (userMessage == null
                || userMessage.isBlank()
                || PRIVATE.matcher(userMessage).find()) return;
        List<CharacterMemory> known = memories.findByUserIdAndCharacterIdOrderById(userId, character.id());
        Decision d = decide(
                character,
                known.stream().map(m -> new Known(m.getId(), m.getContent())).toList(),
                recent,
                userMessage,
                ctx);
        if (d == null || NOOP.equals(d.choice())) return;
        String op = d.choice();
        // 고치기 · 지우기는 확신이 있을 때만 (말의 종류 판정과 같은 문턱): 기억 20개면 보기가 42개라 낮은 확신으로 엉뚱한 기억을 지웠다 (ADR 0047)
        if (!ADD.equals(op) && d.confidence() < props.current().signalMinConfidence()) {
            log.info(
                    "기억 {} 확신 {} < {}: 이번 턴은 그대로 둠",
                    op,
                    d.confidence(),
                    props.current().signalMinConfidence());
            return;
        }
        Optional<CharacterMemory> target =
                known.stream().filter(m -> op.endsWith("_" + m.getId())).findFirst();
        if (op.startsWith("DELETE_")) {
            target.ifPresent(memories::delete);
            return;
        }
        Written w = write(character, target.map(CharacterMemory::getContent).orElse(null), recent, userMessage, ctx);
        // 비동기로 도는 사이 사용자가 대화를 초기화했으면(47) 지운 기억을 되살리지 않는다
        if (messages.existsByRequestIdAndSenderAndHiddenAtIsNotNull(requestId, ChatMessage.USER)) return;
        Instant now = Instant.now(clock);
        if (target.isPresent()) {
            target.get().rewrite(w.content(), requestId, now);
            memories.save(target.get().tagged(w.kind(), w.keywords(), w.importance()));
            return;
        }
        memories.save(new CharacterMemory(userId, character.id(), w.content(), requestId, now)
                .tagged(w.kind(), w.keywords(), w.importance()));
        if (known.size() + 1 > props.current().memoryMax()) drop(character, userId, ctx);
    }

    /** 넘치면 하나 버린다. 결정 모델이 못 고르면 늘 알아야 하는 것(PROFILE)을 뺀 나머지 중 덜 중요한 것부터 ({@link #leastWorth}) */
    private void drop(CharacterInfo character, long userId, LlmContext ctx) {
        List<CharacterMemory> all = memories.findByUserIdAndCharacterIdOrderById(userId, character.id());
        Map<String, String> criteria = new LinkedHashMap<>();
        all.forEach(m -> criteria.put("m" + m.getId(), m.getContent()));
        Decision d = null;
        try {
            d = decider.decide(
                            "캐릭터: " + character.name() + "\n오늘: " + today(),
                            Map.of(
                                    DROP,
                                    new Decider.Question(
                                            "오늘 기준으로 캐릭터가 계속 기억할 가치가 가장 낮은 사실 하나를 고른다 (지난 일정, 덜 중요한 취향 등)", criteria)),
                            ctx)
                    .get(DROP);
        } catch (RuntimeException e) {
            log.warn("버릴 기억 고르기 실패, 덜 중요한 것을 버림: {}", e.toString());
        }
        String choice = d == null ? null : d.choice();
        CharacterMemory victim = all.stream()
                .filter(m -> ("m" + m.getId()).equals(choice))
                .findFirst()
                .orElseGet(() -> leastWorth(all));
        memories.delete(victim);
    }

    /**
     * 결정 모델 없이 버릴 것: PROFILE(이름 · 하는 일)이 아닌 것 중 importance가 가장 낮은 것, 같으면 오래된 것.
     * 전엔 "가장 오래된 것"이라 첫날의 이름 · 하는 일부터 잊었다 (ADR 0047). 전부 PROFILE이면 그중 덜 중요한 것
     */
    static CharacterMemory leastWorth(List<CharacterMemory> all) {
        java.util.Comparator<CharacterMemory> worth = java.util.Comparator.comparingInt(CharacterMemory::getImportance)
                .thenComparing(CharacterMemory::getId);
        return all.stream()
                .filter(m -> !CharacterMemory.PROFILE.equals(m.getKind()))
                .min(worth)
                .orElseGet(() -> all.stream().min(worth).orElseThrow());
    }

    private Written write(
            CharacterInfo character, String current, List<ChatLine> recent, String userMessage, LlmContext ctx) {
        String system = WRITE_SYSTEM
                .replace("{name이/가}", PromptVars.josa(character.name(), "이", "가"))
                .replace("{today}", today().toString());
        String input = (current == null ? "" : "<고칠 기억>\n" + current + "\n</고칠 기억>\n\n")
                + "<앞 대화>\n" + PromptVars.orNone(PromptVars.transcript(recent, character.name()), "없음")
                + "\n</앞 대화>\n\n<사용자의 말>\n" + userMessage + "\n</사용자의 말>";
        Llm.Result r = llm.complete(
                LlmPurpose.MEMORY,
                List.of(new Llm.SystemBlock(system, true)),
                List.of(new Llm.ChatTurn("user", input)),
                ctx,
                null);
        return written(r.text());
    }

    /** 기록 담당의 답 → 기억 한 줄. JSON이 아니면(옛 형식 · 가짜 AI) 그 글을 PROFILE로 */
    public static Written written(String text) {
        JsonNode json = LlmJson.objectIn(text);
        String line = (json == null ? text : String.valueOf(LlmJson.str(json.path("content"))))
                .strip()
                .replaceAll("^[\"“-]\\s*|[\"”]$", "")
                .strip();
        if (line.isEmpty() || line.equals("null")) throw new IllegalStateException("빈 기억");
        if (line.length() > MAX_LENGTH) line = line.substring(0, MAX_LENGTH);
        if (json == null) return new Written(CharacterMemory.PROFILE, line, "", 2);
        String kind = LlmJson.str(json.path("kind"));
        // kind 칸이 없는 답(회고는 content만 받는다)도 PROFILE로. List.of(..).contains(null)은 NPE라 회고가 매번 실패했다 (12/1)
        if (kind == null
                || !List.of(CharacterMemory.PROFILE, CharacterMemory.EVENT, CharacterMemory.THREAD)
                        .contains(kind)) kind = CharacterMemory.PROFILE;
        List<String> keys = new java.util.ArrayList<>();
        json.path("keywords").forEach(k -> {
            String s = k.asString("").strip();
            if (s.length() >= 2 && !s.contains(",")) keys.add(s);
        });
        int importance =
                Math.clamp(LlmJson.num(json.path("importance")) == 0 ? 2 : LlmJson.num(json.path("importance")), 1, 3);
        return new Written(kind, line, String.join(",", keys), importance);
    }

    /** 답장 프롬프트에 넣을 후보 전부 (오래된 것부터). 이번 말에 맞는 것만 고르는 건 MateScene.recall */
    public List<ChatInput.Note> notes(long userId, long characterId) {
        Instant stale = Instant.now(clock).minus(THREAD_FRESH);
        LocalDate today = today();
        return memories.findByUserIdAndCharacterIdOrderById(userId, characterId).stream()
                .map(m -> new ChatInput.Note(
                        // 하다 만 이야기는 THREAD_FRESH 안에 갱신된 것만 첫 대화에 묻는다. 그보다 오래되면 키워드가 나올 때만(EVENT):
                        // 안 그러면 끝났는지 모를 얘기를 연결마다 되물었다
                        CharacterMemory.THREAD.equals(m.getKind())
                                        && m.getUpdatedAt().isBefore(stale)
                                ? CharacterMemory.EVENT
                                : m.getKind(),
                        dated(m.getContent(), today),
                        m.getKeywords().isEmpty()
                                ? List.of()
                                : List.of(m.getKeywords().split(",")),
                        m.getImportance()))
                .toList();
    }

    private static final Pattern DATE = Pattern.compile("(?<!\\d)(1[0-2]|0?[1-9])/(3[01]|[12]\\d|0?[1-9])(?!\\d)");

    /**
     * 기억의 날짜("11/30 면접") 뒤에 오늘과의 거리를 붙인다 → "11/30(오늘) 면접". 답장 카드에는 오늘 날짜를 넣지 않아서
     * (평일 장면에서 "오늘 토요일"이 나왔다, E-8) 메이트가 면접 전에 "어땠어?"를 물었다 (ADR 0047). 첫 날짜 하나만, 같은 해로 본다
     */
    static String dated(String content, LocalDate today) {
        java.util.regex.Matcher m = DATE.matcher(content);
        if (!m.find()) return content;
        LocalDate day;
        try {
            day = LocalDate.of(today.getYear(), Integer.parseInt(m.group(1)), Integer.parseInt(m.group(2)));
        } catch (java.time.DateTimeException e) {
            return content;
        }
        long diff = java.time.temporal.ChronoUnit.DAYS.between(today, day);
        // 해가 바뀌는 즈음: 1월의 "12/25"는 지난해, 12월의 "1/3"은 내년
        if (diff > 182) diff = java.time.temporal.ChronoUnit.DAYS.between(today, day.minusYears(1));
        else if (diff < -182) diff = java.time.temporal.ChronoUnit.DAYS.between(today, day.plusYears(1));
        String when =
                diff == 0 ? "오늘" : diff == 1 ? "내일" : diff == -1 ? "어제" : diff > 0 ? diff + "일 뒤" : (-diff) + "일 전";
        return content.substring(0, m.end()) + "(" + when + ")" + content.substring(m.end());
    }

    /** 이미 아는 사실 (id는 결정 보기 이름에 쓰임) */
    public record Known(long id, String content) {}

    /**
     * 실험실 미리보기: 저장하지 않고 결정과 쓸 한 줄만 보여 준다 (서비스와 같은 질문 · 같은 프롬프트).
     *
     * @param facts 이미 아는 사실 (실험 조건). id는 1부터 순서대로
     */
    public Map<String, Object> preview(
            CharacterInfo character, List<String> facts, List<ChatLine> recent, String userMessage, LlmContext ctx) {
        Map<String, Object> out = new LinkedHashMap<>();
        if (userMessage == null
                || userMessage.isBlank()
                || PRIVATE.matcher(userMessage).find()) {
            out.put("choice", "SKIPPED (개인정보 숫자 · 빈 말)");
            return out;
        }
        List<Known> known = new java.util.ArrayList<>();
        for (int i = 0; i < facts.size(); i++) known.add(new Known(i + 1, facts.get(i)));
        Decision d = decide(character, known, recent, userMessage, ctx);
        out.put("choice", d == null ? null : d.choice());
        out.put("confidence", d == null ? null : d.confidence());
        if (d == null || NOOP.equals(d.choice()) || d.choice().startsWith("DELETE_")) return out;
        String current = known.stream()
                .filter(k -> d.choice().endsWith("_" + k.id()))
                .map(Known::content)
                .findFirst()
                .orElse(null);
        Written w = write(character, current, recent, userMessage, ctx);
        out.put("line", w.content());
        out.put("kind", w.kind());
        out.put("keywords", w.keywords());
        out.put(
                "overflow",
                current == null && known.size() + 1 > props.current().memoryMax());
        return out;
    }

    private Decision decide(
            CharacterInfo character, List<Known> known, List<ChatLine> recent, String userMessage, LlmContext ctx) {
        return decider.decide(state(character, known, recent, userMessage), Map.of(KEEP, keepQuestion(known)), ctx)
                .get(KEEP);
    }

    public static String state(CharacterInfo character, List<Known> known, List<ChatLine> recent, String userMessage) {
        String facts = known.isEmpty()
                ? "없음"
                : known.stream().map(m -> "#" + m.id() + " " + m.content()).collect(Collectors.joining("\n"));
        return "캐릭터: " + character.name() + "\n"
                + "캐릭터가 이미 아는 사실:\n" + facts + "\n"
                + "앞 대화 (맥락으로만 본다):\n" + PromptVars.orNone(PromptVars.transcript(recent, character.name()), "없음")
                + "\n사용자의 마지막 말: " + userMessage;
    }

    // TODO(judgment): J-13 기억할 가치 기준 (임시: 아래 보기 설명). 실험실 평가로 다듬는다
    public static Decider.Question keepQuestion(List<Known> known) {
        Map<String, String> criteria = new LinkedHashMap<>();
        criteria.put(NOOP, "기억할 것이 없다: 인사, 잡담, 맞장구, 그때뿐인 상태(배고파), 이미 아는 사실 그대로");
        criteria.put(
                ADD, "새로 기억할 사실이 있다: 계획 · 앞둔 일(면접 · 약속 날짜), 이어지는 고민 · 감정, 취향 · 습관, 캐릭터와 한 약속, 자기 이야기(하는 일, 불러 달라는 이름)");
        for (Known m : known) {
            criteria.put("UPDATE_" + m.id(), "이미 아는 사실 #" + m.id() + "(" + m.content() + ")에 새 내용을 더하거나 바뀐 내용으로 고친다");
            criteria.put(
                    "DELETE_" + m.id(), "이미 아는 사실 #" + m.id() + "(" + m.content() + ")가 이제 틀렸다 (그만뒀다, 취소했다, 아니라고 했다)");
        }
        return new Decider.Question("사용자의 마지막 말에서 캐릭터가 사용자에 대해 기억할 것을 어떻게 할지 하나 고른다", criteria);
    }

    private LocalDate today() {
        return LocalDate.now(clock.withZone(ClockConfig.KST));
    }
}
