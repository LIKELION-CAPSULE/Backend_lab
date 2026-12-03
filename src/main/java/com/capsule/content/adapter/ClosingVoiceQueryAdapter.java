package com.capsule.content.adapter;

import com.capsule.content.api.ClosingVoiceQuery;
import com.capsule.content.domain.CharacterEntity;
import com.capsule.content.repository.CharacterRepository;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.yaml.snakeyaml.Yaml;

/**
 * 마무리 한마디 음성 표 (api.md 22 '한마디 음성'). 표는 {@code com/capsule/content/closing-voices.yml}:
 * 메이트 이름(characters.name)마다 문장 → 공개 버킷 경로. 앱이 뜰 때 한 번 읽는다
 */
@Service
@Transactional(readOnly = true)
public class ClosingVoiceQueryAdapter implements ClosingVoiceQuery {

    static final String RESOURCE = "com/capsule/content/closing-voices.yml";

    private final CharacterRepository characters;
    private final ContentMapper mapper;
    /** 메이트 이름 → (문장 → 경로) */
    private final Map<String, Map<String, String>> table;

    @Autowired
    public ClosingVoiceQueryAdapter(CharacterRepository characters, ContentMapper mapper) {
        this(characters, mapper, load(RESOURCE));
    }

    ClosingVoiceQueryAdapter(
            CharacterRepository characters, ContentMapper mapper, Map<String, Map<String, String>> table) {
        this.characters = characters;
        this.mapper = mapper;
        this.table = table;
    }

    @Override
    public Optional<String> audioUrl(long mateId, String line) {
        if (line == null || line.isBlank() || table.isEmpty()) return Optional.empty();
        return characters
                .findById(mateId)
                .map(CharacterEntity::getName)
                .map(table::get)
                .map(lines -> lines.get(line.strip()))
                .map(mapper::asset);
    }

    /**
     * 표 읽기. 모양: {@code 채린: [ { text: "...", audio: voice/closing/chaerin/01.mp3 } ]}. 비었거나 줄이 틀리면
     * 시작에 실패한다(조용히 소리가 빠지지 않게)
     */
    @SuppressWarnings("unchecked")
    static Map<String, Map<String, String>> load(String resource) {
        Object root;
        try (InputStream in = new ClassPathResource(resource).getInputStream()) {
            root = new Yaml().load(in);
        } catch (IOException e) {
            throw new UncheckedIOException("마무리 한마디 음성 표를 읽지 못함: " + resource, e);
        }
        Map<String, Map<String, String>> table = new HashMap<>();
        if (root == null) return table; // 아직 녹음 없음
        if (!(root instanceof Map<?, ?> mates)) throw invalid(resource, "맨 위는 메이트 이름 → 목록");
        mates.forEach((mate, lines) -> {
            if (lines == null) return;
            if (!(lines instanceof List<?> list)) throw invalid(resource, mate + ": 목록이어야 함");
            Map<String, String> byText = table.computeIfAbsent(String.valueOf(mate), k -> new HashMap<>());
            for (Object item : list) {
                if (!(item instanceof Map<?, ?> entry)
                        || !(entry.get("text") instanceof String text)
                        || !(entry.get("audio") instanceof String audio)
                        || text.isBlank()
                        || audio.isBlank()) {
                    throw invalid(resource, mate + ": 줄마다 text · audio가 있어야 함 " + item);
                }
                if (byText.put(text.strip(), audio.strip()) != null) {
                    throw invalid(resource, mate + ": 같은 문장이 두 번 " + text);
                }
            }
        });
        return table;
    }

    private static IllegalStateException invalid(String resource, String why) {
        return new IllegalStateException("마무리 한마디 음성 표가 틀림 (" + resource + "): " + why);
    }
}
