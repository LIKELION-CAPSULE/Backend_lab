package com.capsule.dialogue.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.capsule.common.settings.RuntimeSettings;
import com.capsule.dialogue.domain.CharacterMemory;
import com.capsule.dialogue.dto.ChatInput.Note;
import com.capsule.dialogue.repository.CharacterMemoryRepository;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** 기억 후보: 오래된 하다 만 이야기는 첫 대화에 다시 묻지 않는다 (B11), 자음뿐인 말은 기억 정리를 안 부른다 (B12). DB · LLM 없음 */
class MemoryKeeperTest {

    static final Instant NOW = Instant.parse("2026-11-30T03:00:00Z");

    static CharacterMemory memory(String kind, String content, Instant updatedAt) {
        return new CharacterMemory(1, 2, content, UUID.randomUUID(), updatedAt).tagged(kind, "면접", 3);
    }

    @Test
    void staleThreadsAreOnlyRecalledByKeyword() {
        CharacterMemoryRepository repo = mock(CharacterMemoryRepository.class);
        when(repo.findByUserIdAndCharacterIdOrderById(1, 2))
                .thenReturn(List.of(
                        memory(CharacterMemory.THREAD, "사용자는 다음 주 면접", NOW.minus(Duration.ofDays(3))),
                        memory(CharacterMemory.THREAD, "사용자는 지난달 면접 봄", NOW.minus(Duration.ofDays(8))),
                        memory(CharacterMemory.PROFILE, "사용자는 디자이너", NOW.minus(Duration.ofDays(30)))));
        MemoryKeeper keeper = new MemoryKeeper(
                null, null, repo, null, RuntimeSettings.fixed(YmlDefaults.DIALOGUE), Clock.fixed(NOW, ZoneOffset.UTC));

        assertThat(keeper.notes(1, 2))
                .extracting(Note::kind)
                .containsExactly(CharacterMemory.THREAD, CharacterMemory.EVENT, CharacterMemory.PROFILE);
    }

    @Test
    void onlyJamoOrDotsSkipsTheMemoryWriter() {
        for (String nothing : List.of("ㅇㅇ", "ㅋㅋㅋㅋ", "…", "ㅎㅎ!"))
            assertThat(MateScene.reactionOnly(nothing)).as(nothing).isTrue();
        // 심심하다는 말 · 되묻기 · 우는 말은 돌린다 (사실이 담길 수 있다)
        for (String something : List.of("요즘 심심해서 기타 배워", "왜?", "ㅠㅠ 면접 망함"))
            assertThat(MateScene.reactionOnly(something)).as(something).isFalse();
    }
}
