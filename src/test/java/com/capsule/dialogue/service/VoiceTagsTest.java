package com.capsule.dialogue.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.capsule.dialogue.dto.CharacterContent;
import com.capsule.dialogue.dto.CharacterContent.Voice;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** 목소리 태그 (ADR 0045): 답의 '목소리:' 줄 → 공급자 태그. 음성에만 붙고 글 · 화면에는 안 나간다 */
class VoiceTagsTest {

    static final Voice VOICE = new Voice(
            List.of(new Voice.Tag("속삭임", "[whispers]", "조용히"), new Voice.Tag("신남", "[excited]", null)),
            List.of(new Voice.Tag("피식", "[chuckles]", "살짝 웃을 때")));

    static CharacterContent mate(Voice voice) {
        return new CharacterContent(
                1,
                "chaerin",
                1,
                "채린",
                "bible",
                "",
                "MINOR",
                List.of("기쁨"),
                Map.of(),
                Map.of(),
                List.of(),
                Map.of(),
                Map.of(),
                List.of(),
                List.of(),
                voice);
    }

    @Test
    void pickTakesOneDeliveryAndOneSoundAndDropsUnknownNames() {
        assertThat(VOICE.pick("피식, 속삭임, 신남")).isEqualTo(new Voice.Picked("[whispers]", "[chuckles]"));
        assertThat(VOICE.pick("고함 · 신남")).isEqualTo(new Voice.Picked("[excited]", ""));
        assertThat(VOICE.pick("")).isEqualTo(Voice.Picked.NONE);
        assertThat(VOICE.pick(null)).isEqualTo(Voice.Picked.NONE);
        assertThat(VOICE.pick("속삭임(조용히)")).isEqualTo(new Voice.Picked("[whispers]", ""));
    }

    @Test
    void copiesKeepTheTagsAndTheScreenEventHasNoVoice() {
        // 장면 사본(at) · 실험실 저장(withVersion)에서 태그가 지워지면 단계 2 이상 · 저장 뒤로 목소리가 안 붙는다
        CharacterContent c = mate(VOICE);
        assertThat(c.withVersion(2).voice()).isEqualTo(VOICE);
        assertThat(c.withEpisodes(List.of(new CharacterContent.Episode("ep2", "둘", "장면")))
                        .voice())
                .isEqualTo(VOICE);
        // 28 reply 이벤트 data: 목소리 줄은 화면에 안 나간다
        assertThat(com.capsule.dialogue.client.LlmJson.write(new DialogueService.Partial("왔어?", null, "속삭임")))
                .doesNotContain("voice")
                .doesNotContain("속삭임");
    }

    @Test
    void theVoiceLineIsHiddenFromTheScreenAndKeptForTheVoice() {
        MateScene.Reply r = MateScene.parse("표정: 기쁨\n목소리: 속삭임\n지문: 고개를 든다.\n말: 왔어?");
        assertThat(r.line()).isEqualTo("왔어?");
        assertThat(r.narration()).isEqualTo("고개를 든다.");
        assertThat(r.voice()).isEqualTo("속삭임");
        // 다음 턴 프롬프트의 앞 답에는 표정만 (목소리를 따라 고르지 않게)
        assertThat(MateScene.withoutNarration(r.aside())).isEqualTo("표정: 기쁨");

        // 스트리밍: 줄이 다 와야 이름이 끝난 것, 말 칸으로 새지 않는다
        assertThat(MateScene.voiceLine("표정: 기쁨\n목소리: 속삭")).isNull();
        assertThat(MateScene.voiceLine("표정: 기쁨\n목소리: 속삭임\n지")).isEqualTo("속삭임");
        assertThat(ReplyStream.partial("표정: 기쁨\n목소리: 속삭임\n말: 왔")).isEqualTo("왔");
        assertThat(ReplyStream.partial("표정: 기쁨\n목소")).isNull();
    }

    @Test
    void theFormatHasAVoiceLineOnlyForMatesWithTags() {
        String with = MateScene.format(mate(VOICE));
        assertThat(with).contains("네 줄로 쓴다", "목소리:", "속삭임(조용히), 신남", "피식(살짝 웃을 때)");
        String without = MateScene.format(mate(Voice.NONE));
        assertThat(without).contains("세 줄로 쓴다").doesNotContain("목소리:");
    }

    @Test
    void deliveryGoesOnEveryPieceAndTheSoundOnlyOnTheFirst() {
        VoiceStreamTest.EchoTts tts = new VoiceStreamTest.EchoTts();
        VoiceStream v = new VoiceStream(tts, "v", null, 1.0, null, VOICE, 6, c -> true);
        v.onText("알지.", "피식, 속삭임");
        v.finish("알지. 그 녀석 맞아!");
        v.await(Duration.ofSeconds(5));
        assertThat(tts.asked).extracting(s -> s.tags()).containsExactly("[chuckles] [whispers]", "[whispers]");

        // 첫 조각이 읽을 게 없으면(ㅋㅋ) 소리 태그는 다음 조각으로
        VoiceStreamTest.EchoTts laugh = new VoiceStreamTest.EchoTts();
        VoiceStream u = new VoiceStream(laugh, "v", null, 1.0, null, VOICE, 6, c -> true);
        u.onText("ㅋㅋㅋ.", "피식");
        u.finish("ㅋㅋㅋ. 진짜 그랬어?");
        u.await(Duration.ofSeconds(5));
        assertThat(laugh.asked).extracting(s -> s.tags()).containsExactly("[chuckles]");

        // 대체 대사로 바뀌면 원래 답이 고른 목소리는 버린다
        VoiceStreamTest.EchoTts again = new VoiceStreamTest.EchoTts();
        VoiceStream w = new VoiceStream(again, "v", null, 1.0, null, VOICE, 6, c -> true);
        w.finishInstead("잠깐만, 다시 말해 줄래?");
        w.await(Duration.ofSeconds(5));
        assertThat(again.asked).allSatisfy(s -> assertThat(s.tags()).isNull());
    }
}
