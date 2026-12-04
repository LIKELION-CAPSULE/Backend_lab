package com.capsule.dialogue.config;

import com.capsule.content.api.CharacterQuery;
import com.capsule.content.api.ContentTypes.CharacterInfo;
import com.capsule.dialogue.dto.CharacterContent;
import com.capsule.dialogue.dto.CharacterContent.Line;
import com.capsule.dialogue.repository.CharacterContentRepository;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.stereotype.Component;
import org.yaml.snakeyaml.Yaml;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.json.JsonMapper;

/**
 * classpath:characters/<code>/ 폴더의 캐릭터 설정을 DB로 불러온다 (ADR 0022 결정 15). 폴더는 파일 다섯으로 나뉜다 (ADR 0059):
 * profile.yml(매 턴 프롬프트에 들어가는 것 + 로어북 + 에피소드 장면) · topics.yml(에피소드 code → 소재) · screen.yml(에피소드 code →
 * 화면 문구 · 배경 · 의상) · lines.yml(미리 쓴 대사) · quality.yml(대화 예시 + 품질 테스트 대본). profile.yml만 필수고 나머지는 있으면 합친다
 * (옛 한 파일 모양도 그대로 읽힌다). 합친 결과가 {@link ProfileFile}.
 * 시작할 때 폴더 파일 전체의 sha256을 DB의 content_hash와 견준다: 같으면 그대로 두고, 다르거나(파일을 고침) DB에 없으면
 * (처음 · 해시 도입 전 · 실험실 저장) 파일로 다시 불러온다. version은 정보용으로 저장 · 로그만 하고 견주지 않는다
 * (사람이 안 올려도 들어간다). 실험실에서 고친 설정(lab_edited_at)은 실험실이 켜져 있으면(capsule.llm.lab.enabled) 덮지 않는다:
 * 실험실이 "파일에 새 버전"을 띄우고, 사람이 [파일 값으로 바꾸기](reseed)를 눌러야 들어간다. 실험실이 꺼진 운영에서는 git이
 * 원본이라 실험실 수정본도 파일로 덮는다.
 * 붙을 characters 행(content 모듈)은 profile.yml의 characterName으로 찾는다 (id는 DB마다 다르다). 없으면 건너뛴다.
 * 해시와 상관없이 다시 불러오려면 실험실 reseed. 파일이 깨졌거나 DB가 준비되지 않았어도 앱은 뜬다: 그 캐릭터만 건너뛰고(설정이 없으면 LLM 없이 미리 쓴 대사 · 대체 대사로 답함, ADR 0051) 로그를 남긴다.
 */
@Component
@RequiredArgsConstructor
public class CharacterContentSeeder implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(CharacterContentSeeder.class);
    private static final JsonMapper JSON = JsonMapper.builder()
            .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
            .disable(DeserializationFeature.FAIL_ON_NULL_FOR_PRIMITIVES) // 빠진 숫자 칸은 0
            .build();

    /** 폴더의 파일. profile.yml만 필수. 해시도 이 순서로 이어 붙여 센다 */
    static final List<String> PARTS = List.of("profile.yml", "topics.yml", "screen.yml", "lines.yml", "quality.yml");

    /** 폴더 다섯 파일을 합친 모양 (= 옛 profile.yml 한 파일 모양) */
    public record ProfileFile(
            Integer version,
            String characterName,
            String speaker,
            String safety,
            List<String> expressions,
            Map<String, String> expressionGuide,
            String bible,
            String rules,
            Map<String, List<LineFile>> lines,
            List<CharacterContent.Lore> lore,
            List<CharacterContent.Episode> episodes,
            CharacterContent.Voice voice,
            com.capsule.dialogue.dto.CharacterQuality quality,
            List<CharacterContent.Example> examples) {}

    public record LineFile(String text, String expression, Integer minStage) {}

    private final CharacterContentRepository contents;
    private final CharacterQuery characters;
    private final LlmProperties llm;

    @Override
    public void run(ApplicationArguments args) throws IOException {
        for (Resource r :
                new PathMatchingResourcePatternResolver().getResources("classpath*:characters/*/profile.yml")) {
            String code = folder(r);
            try {
                seed(code, false);
            } catch (RuntimeException e) {
                log.error("캐릭터 설정 {}을 불러오지 못해 건너뜀 (앱은 계속 뜬다)", code, e);
            }
        }
    }

    /**
     * @return 불러온 캐릭터 id. 파일 해시가 DB와 같거나(overwrite가 아닐 때), 실험실이 켜진 채 실험실에서 고쳤거나, 붙을 캐릭터 행이
     * 없으면 빈 값. overwrite(실험실 reseed)면 해시와 상관없이 git 값으로 덮는다.
     */
    public Optional<Long> seed(String code, boolean overwrite) {
        ProfileFile p = profile(code);
        int fileVersion = p.version() == null ? 0 : p.version();
        String fileHash = sha256(folderBytes(code));
        Optional<String> dbHash = contents.hashOf(code);
        if (!overwrite && dbHash.isPresent() && dbHash.get().equals(fileHash)) {
            log.info("캐릭터 설정 {}은 그대로 둠 (파일이 바뀌지 않음, 버전 {})", code, fileVersion);
            return Optional.empty();
        }
        boolean labEdited = contents.labEditedAt(code).isPresent();
        if (!overwrite && labEdited && llm.lab().enabled()) {
            log.warn("캐릭터 설정 {}은 실험실에서 고쳐서 그대로 둠 (파일이 바뀜, 실험실 [파일 값으로 바꾸기]로 들어감)", code);
            return Optional.empty();
        }
        if (p.characterName() == null || p.characterName().isBlank())
            throw new IllegalStateException("characters/" + code + "/profile.yml에 characterName이 없음");
        Optional<Long> id = characterIdOf(p.characterName());
        if (id.isEmpty()) {
            log.warn("이름이 {}인 활성 캐릭터 행이 없어 {} 설정을 건너뜀 (그 캐릭터는 LLM 없이 대체 대사로 답함)", p.characterName(), code);
            return Optional.empty();
        }
        // 그 캐릭터에 다른 폴더(code)의 설정이 이미 있으면 덮지 않는다: 실험실에서 고친 DB 원본을 지키려고.
        // 다만 그 설정 파일이 다른 이름의 캐릭터 것이면(캐릭터 1 말포이 → 채린으로 바뀜, 2026-11-29) 남은 옛 설정이라 덮는다
        Optional<String> attached = contents.codeOf(id.get());
        if (!overwrite
                && attached.isPresent()
                && !attached.get().equals(code)
                && keepAttached(attached.get(), p.characterName())) {
            log.warn("캐릭터 {}에 다른 설정({})이 이미 있어 {}을 불러오지 않음 (덮으려면 실험실 reseed)", id.get(), attached.get(), code);
            return Optional.empty();
        }
        contents.replace(build(code, p, id.get()), null, fileHash);
        if (overwrite) log.info("캐릭터 설정을 파일로 덮음 (reseed): {} 버전 {} → 캐릭터 {}", code, fileVersion, id.get());
        else if (labEdited)
            log.info("캐릭터 설정의 실험실 수정본을 파일로 덮음 (실험실 꺼짐): {} 버전 {} → 캐릭터 {}", code, fileVersion, id.get());
        else if (dbHash.isPresent()) log.info("캐릭터 설정을 바뀐 파일로 다시 불러옴: {} 버전 {} → 캐릭터 {}", code, fileVersion, id.get());
        else log.info("캐릭터 설정을 불러옴: {} 버전 {} → 캐릭터 {}", code, fileVersion, id.get());
        return id;
    }

    /** profile.yml의 version. 그 폴더가 없으면 빈 값 (실험실 '파일에 새 버전' 표시) */
    public Optional<Integer> fileVersion(String code) {
        try {
            Integer v = profile(code).version();
            return Optional.of(v == null ? 0 : v);
        } catch (RuntimeException e) { // 파일이 없거나 깨졌으면 표시만 빼고 실험실은 연다
            return Optional.empty();
        }
    }

    /** 활성 캐릭터 중 이름이 같은(앞뒤 공백 무시) 하나. 여럿이면 어느 쪽인지 모르므로 빈 값 (2026-11-23 룸 삭제 뒤 전체에서) */
    private Optional<Long> characterIdOf(String name) {
        List<Long> ids = characters.active().stream()
                .filter(ch -> ch.name().strip().equals(name.strip()))
                .map(CharacterInfo::id)
                .distinct()
                .toList();
        if (ids.size() > 1) log.warn("이름이 {}인 캐릭터가 여럿이라 고르지 않음: {}", name, ids);
        return ids.size() == 1 ? Optional.of(ids.getFirst()) : Optional.empty();
    }

    /** 폴더(다섯 파일 합침) → 캐릭터 id에 붙일 설정 */
    public static CharacterContent load(String code, long characterId) {
        return build(code, profile(code), characterId);
    }

    /** quality.yml의 품질 테스트 대본. 없으면 빈 칸 (DB에는 넣지 않는다) */
    public static com.capsule.dialogue.dto.CharacterQuality quality(String code) {
        com.capsule.dialogue.dto.CharacterQuality q = profile(code).quality();
        return q == null ? new com.capsule.dialogue.dto.CharacterQuality(null, null, null) : q;
    }

    /**
     * 캐릭터에 이미 붙은 다른 설정(code)을 지킬지. 그 설정 파일이 이 이름의 캐릭터 것이면 지킨다(같은 캐릭터의 다른 폴더).
     * 실험실에서 고쳤거나 파일이 없으면(실험실 전용 · 지운 폴더) 원본이 DB뿐이라 지킨다. 다른 이름의 캐릭터 파일이면 남은 옛 설정이라 덮는다
     */
    private boolean keepAttached(String code, String name) {
        if (contents.labEditedAt(code).isPresent()) return true;
        try {
            return name.strip()
                    .equals(String.valueOf(profile(code).characterName()).strip());
        } catch (RuntimeException e) {
            return true;
        }
    }

    /**
     * 폴더 다섯 파일을 한 모양으로 합친다 (ADR 0059). topics.yml · screen.yml은 에피소드 code별 맵이라 episodes의 같은 code 항목에 넣고,
     * lines.yml은 lines 칸, quality.yml은 quality 칸(그 안의 examples는 최상위 examples)으로. 없는 파일은 건너뛴다
     */
    @SuppressWarnings("unchecked")
    private static ProfileFile profile(String code) {
        Map<String, Object> root = new LinkedHashMap<>(yaml(code, "profile.yml"));
        Map<String, Object> topics = yaml(code, "topics.yml");
        Map<String, Object> screen = yaml(code, "screen.yml");
        Map<String, Object> lines = yaml(code, "lines.yml");
        Map<String, Object> quality = new LinkedHashMap<>(yaml(code, "quality.yml"));
        List<Object> episodes = root.get("episodes") instanceof List<?> l ? (List<Object>) l : List.of();
        List<Object> codes = new ArrayList<>();
        for (Object o : episodes) {
            Map<String, Object> ep = (Map<String, Object>) o;
            Object epCode = ep.get("code");
            codes.add(epCode);
            if (topics.containsKey(epCode)) ep.put("topics", topics.get(epCode));
            if (screen.get(epCode) instanceof Map<?, ?> s) {
                // screen.yml이 profile.yml의 칸(prompt · tone …)을 소리 없이 덮지 않게
                for (Map.Entry<?, ?> e : s.entrySet())
                    if (ep.putIfAbsent((String) e.getKey(), e.getValue()) != null)
                        throw new IllegalStateException("characters/" + code + "/screen.yml " + epCode + "."
                                + e.getKey() + "은 profile.yml에도 있음");
            }
        }
        // 에피소드 code 오타(EP0l 등)는 그 장면의 소재 · 화면 문구가 조용히 빠지므로 막는다
        for (String file : List.of("topics.yml", "screen.yml")) {
            Map<String, Object> m = file.equals("topics.yml") ? topics : screen;
            List<String> orphan =
                    m.keySet().stream().filter(k -> !codes.contains(k)).toList();
            if (!orphan.isEmpty())
                throw new IllegalStateException(
                        "characters/" + code + "/" + file + "의 에피소드 code가 profile.yml에 없음: " + orphan);
        }
        if (!lines.isEmpty()) root.put("lines", lines);
        if (!quality.isEmpty()) {
            Object examples = quality.remove("examples");
            if (examples != null) root.put("examples", examples);
            root.put("quality", quality);
        }
        return JSON.convertValue(root, ProfileFile.class);
    }

    /** characters/<code>/<file>의 YAML 맵. profile.yml은 필수, 나머지는 없으면 빈 맵 */
    @SuppressWarnings("unchecked")
    private static Map<String, Object> yaml(String code, String file) {
        byte[] b = bytesOrNull("characters/" + code + "/" + file);
        if (b == null) {
            if (file.equals("profile.yml"))
                throw new IllegalStateException("리소스 없음: characters/" + code + "/profile.yml");
            return Map.of();
        }
        Object doc = new Yaml().load(new String(b, StandardCharsets.UTF_8));
        return doc == null ? Map.of() : (Map<String, Object>) doc;
    }

    /** 폴더 파일을 PARTS 순서로 이어 붙인 바이트 (해시용). 파일 하나를 고치거나 더해도 해시가 바뀐다 */
    private static byte[] folderBytes(String code) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        for (String file : PARTS) {
            byte[] b = bytesOrNull("characters/" + code + "/" + file);
            if (b == null) continue;
            out.writeBytes((file + "\n").getBytes(StandardCharsets.UTF_8));
            out.writeBytes(b);
        }
        return out.toByteArray();
    }

    /** classpath 텍스트 파일 (PromptSeeder도 씀) */
    public static String read(String path) {
        byte[] b = bytesOrNull(path);
        if (b == null) throw new IllegalStateException("리소스 없음: " + path);
        return new String(b, StandardCharsets.UTF_8);
    }

    /** classpath 파일 바이트 그대로, 없으면 null (.gitattributes가 LF를 강제해 OS마다 같다) */
    private static byte[] bytesOrNull(String path) {
        try (InputStream in = CharacterContentSeeder.class.getClassLoader().getResourceAsStream(path)) {
            return in == null ? null : in.readAllBytes();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static String sha256(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static CharacterContent build(String code, ProfileFile p, long characterId) {
        List<Line> lines = new ArrayList<>();
        (p.lines() == null ? Map.<String, List<LineFile>>of() : p.lines()).forEach((situation, list) -> {
            for (int i = 0; i < list.size(); i++) {
                LineFile l = list.get(i);
                lines.add(new Line(situation, l.minStage() == null ? 1 : l.minStage(), i, l.text(), l.expression()));
            }
        });
        // 표정 이름은 모델 표정 파일 이름이라 한 글자만 달라도 화면 표정이 말없이 안 바뀐다: 목록 밖 이름은 불러오지 않는다
        List<String> faces = p.expressions() == null ? List.of() : p.expressions();
        List<String> unknown = new ArrayList<>();
        lines.stream()
                .map(Line::expression)
                .filter(e -> e != null && !faces.contains(e))
                .forEach(unknown::add);
        if (p.expressionGuide() != null)
            p.expressionGuide().keySet().stream()
                    .filter(e -> !faces.contains(e))
                    .forEach(unknown::add);
        if (!unknown.isEmpty())
            throw new IllegalStateException("characters/" + code + "/: expressions에 없는 표정 "
                    + unknown.stream().distinct().toList());
        if (p.voice() != null) {
            // 이름이 겹치거나 태그가 비면 '목소리:' 줄의 이름이 엉뚱한 태그로 가거나 아무것도 안 붙는다
            List<CharacterContent.Voice.Tag> all =
                    new java.util.ArrayList<>(p.voice().delivery());
            all.addAll(p.voice().sounds());
            List<String> names =
                    all.stream().map(CharacterContent.Voice.Tag::name).toList();
            if (names.stream().distinct().count() != names.size()
                    || all.stream().anyMatch(t -> blank(t.name()) || blank(t.tag())))
                throw new IllegalStateException("characters/" + code + "/profile.yml voice: 이름이 겹치거나 이름 · 태그가 비었음");
        }
        return new CharacterContent(
                characterId,
                code,
                p.version() == null ? 0 : p.version(),
                p.speaker(),
                p.bible().strip(),
                p.rules() == null ? "" : p.rules().strip(),
                p.safety(),
                p.expressions(),
                p.expressionGuide() == null ? Map.of() : p.expressionGuide(),
                lines,
                p.lore(),
                p.episodes(),
                p.voice(),
                p.examples());
    }

    private static boolean blank(String s) {
        return s == null || s.isBlank();
    }

    /** classpath:characters/<code>/profile.yml → code */
    private static String folder(Resource r) throws IOException {
        String path = java.net.URLDecoder.decode(r.getURL().getPath(), StandardCharsets.UTF_8);
        String[] parts = path.split("/");
        return parts[parts.length - 2];
    }
}
