package com.capsule.content.adapter;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;

import com.capsule.content.domain.CharacterEntity;
import com.capsule.content.repository.CharacterRepository;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;

/** 마무리 한마디 음성 표 (api.md 22 '한마디 음성'): 문장이 글자 그대로 같을 때만 URL */
class ClosingVoiceQueryTest {

    static final String LINE = "내일도 늦으면 딸기우유 쏘는 거다. …조심히 가.";

    final CharacterRepository characters = mock(CharacterRepository.class);
    final ContentMapper mapper = new ContentMapper("https://cdn.capsule.invalid/");

    @Test
    void sameSentenceOfThatMateGetsTheCdnUrl() {
        CharacterEntity chaerin = mate("채린"); // 스텁 안에서 다른 목을 만들지 않게 먼저
        CharacterEntity dohyun = mate("서도현");
        given(characters.findById(1L)).willReturn(Optional.of(chaerin));
        given(characters.findById(2L)).willReturn(Optional.of(dohyun));
        ClosingVoiceQueryAdapter voices = new ClosingVoiceQueryAdapter(
                characters, mapper, Map.of("채린", Map.of(LINE, "voice/closing/chaerin/01.mp3")));

        assertThat(voices.audioUrl(1L, LINE)).contains("https://cdn.capsule.invalid/voice/closing/chaerin/01.mp3");
        assertThat(voices.audioUrl(1L, "  " + LINE + " ")).isPresent(); // 앞뒤 공백만 다르면 같은 문장
        assertThat(voices.audioUrl(1L, LINE.replace("딸기우유", "초코우유"))).isEmpty(); // 고친 문장
        assertThat(voices.audioUrl(2L, LINE)).isEmpty(); // 다른 메이트
        assertThat(voices.audioUrl(9L, LINE)).isEmpty(); // 없는 메이트
        assertThat(voices.audioUrl(1L, null)).isEmpty();
    }

    /** 앱에 들어가는 표는 녹음을 올리기 전이라 비어 있다: 시작은 되고 늘 빈 값 */
    @Test
    void shippedTableLoadsAndIsEmptyUntilRecordingsAreUploaded() {
        assertThat(ClosingVoiceQueryAdapter.load(ClosingVoiceQueryAdapter.RESOURCE))
                .isEmpty();
    }

    @Test
    void tableWithLinesLoadsAndBrokenTableFailsAtStartup() {
        Map<String, Map<String, String>> table =
                ClosingVoiceQueryAdapter.load("com/capsule/content/closing-voices-sample.yml");
        assertThat(table.get("채린")).containsEntry(LINE, "voice/closing/chaerin/01.mp3");
        assertThat(table.get("서도현")).hasSize(1);

        assertThatThrownBy(() -> ClosingVoiceQueryAdapter.load("com/capsule/content/closing-voices-broken.yml"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("text · audio");
        assertThatThrownBy(() -> ClosingVoiceQueryAdapter.load("com/capsule/content/closing-voices-duplicate.yml"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("같은 문장");
    }

    static CharacterEntity mate(String name) {
        CharacterEntity c = mock(CharacterEntity.class);
        given(c.getName()).willReturn(name);
        return c;
    }
}
