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
        assertThat(com.capsule.dialogue.client.LlmJson.write(
                        new DialogueService.Partial("왔어?", null, "속삭임", List.of())))
                .doesNotContain("voice")
                .doesNotContain("속삭임");
    }

    @Test
    void theVoiceLineIsHiddenFromTheScreenAndKeptForTheVoice() {
        MateScene.Reply r = MateScene.parse(
                "{\"expression\":\"기쁨\",\"voice\":\"[whispers]\",\"sound\":\"\",\"line\":\"왔어?\",\"narration\":\"고개를 든다.\"}");
        assertThat(r.line()).isEqualTo("왔어?");
        assertThat(r.narration()).isEqualTo("고개를 든다.");
        assertThat(r.voice()).isEqualTo("[whispers]");
        // 다음 턴 프롬프트의 앞 답에는 표정만 (목소리를 따라 고르지 않게)
        assertThat(MateScene.withoutNarration(r.aside())).isEqualTo("표정: 기쁨");
        // 옛 세 줄 글은 읽지 않는다 (ADR 0054): 목소리 · 대사 모두 없음
        assertThat(MateScene.voiceLine("표정: 기쁨\n목소리: 속삭임\n말: 왔")).isNull();
        assertThat(ReplyStream.partial("표정: 기쁨\n목소리: 속삭임\n말: 왔")).isNull();
    }

    @Test
    void theFormatHasAVoiceLineOnlyForMatesWithTags() {
        String with = MateScene.format(mate(VOICE));
        // 태그 이름만, when은 안 나간다 (ADR 0053)
        assertThat(with)
                .contains("voice:", "- [whispers]\n", "- [excited]\n", "sound:", "- [chuckles]")
                .doesNotContain("조용히", "살짝 웃을 때");
        String without = MateScene.format(mate(Voice.NONE));
        assertThat(without).doesNotContain("voice:", "sound:");
    }

    @Test
    void theSchemaLimitsExpressionVoiceAndSoundToTheListsInGenerationOrder() {
        // 구조화 출력 (ADR 0050): 목록 밖은 공급자가 막는다. 목소리가 말보다, 말이 지문보다 먼저 만들어진다
        tools.jackson.databind.JsonNode s = MateScene.schema(mate(VOICE), true);
        assertThat(s.path("properties").propertyNames()).containsExactly("voice", "sound", "lines", "narration");
        assertThat(s.path("required").valueStream().map(v -> v.asString()).toList())
                .containsExactly("voice", "sound", "lines", "narration");
        assertThat(s.path("additionalProperties").asBoolean()).isFalse();
        // 문장마다 표정 → 말 (표정이 그 문장보다 먼저 만들어진다)
        tools.jackson.databind.JsonNode sentence =
                s.path("properties").path("lines").path("items");
        assertThat(sentence.path("properties").propertyNames()).containsExactly("expression", "line");
        assertThat(sentence.path("required").size()).isEqualTo(2);
        assertThat(sentence.path("additionalProperties").asBoolean()).isFalse();
        assertThat(sentence.path("properties")
                        .path("expression")
                        .path("enum")
                        .valueStream()
                        .map(v -> v.asString())
                        .toList())
                .containsExactly("기쁨");
        assertThat(s.path("properties")
                        .path("voice")
                        .path("enum")
                        .valueStream()
                        .map(v -> v.asString())
                        .toList())
                .containsExactly("", "[whispers]", "[excited]");
        assertThat(s.path("properties")
                        .path("sound")
                        .path("enum")
                        .valueStream()
                        .map(v -> v.asString())
                        .toList())
                .containsExactly("", "[chuckles]");
        // 태그가 없는 메이트는 목소리 칸이 없다. 지문을 안 쓰는 턴도 칸 순서는 같다 (빈 값만 허용, ADR 0053)
        assertThat(MateScene.schema(mate(Voice.NONE), true).path("properties").propertyNames())
                .containsExactly("lines", "narration");
        assertThat(MateScene.schema(mate(VOICE), false).path("properties").propertyNames())
                .containsExactly("voice", "sound", "lines", "narration");
        assertThat(MateScene.schema(mate(VOICE), false)
                        .path("required")
                        .valueStream()
                        .map(v -> v.asString())
                        .toList())
                .containsExactly("voice", "sound", "lines", "narration");
    }

    @Test
    void aStructuredReplyIsReadIntoTheSameFieldsAndStoredAsTheOldAside() {
        String raw = "{\"expression\":\"기쁨\",\"voice\":\"[whispers]\",\"sound\":\"[chuckles]\",\"line\":\"왔어?\","
                + "\"narration\":\"고개를 든다.\"}";
        MateScene.Reply r =
                MateScene.reply(new com.capsule.dialogue.client.Llm.Result(raw, null, null, 0, "end_turn", false));
        assertThat(r.line()).isEqualTo("왔어?");
        assertThat(r.narration()).isEqualTo("고개를 든다.");
        assertThat(r.emotion()).isEqualTo("기쁨");
        // 저장되는 숨긴 칸은 예전 줄 모양 (aside를 읽는 코드 · 다음 턴 프롬프트가 그대로)
        assertThat(r.aside()).isEqualTo("표정: 기쁨\n목소리: [chuckles], [whispers]\n지문: 고개를 든다.");
        assertThat(VOICE.pick(r.voice())).isEqualTo(new Voice.Picked("[whispers]", "[chuckles]"));
        // 빈 말투 · 소리는 태그 없음
        MateScene.Reply plain = MateScene.parse(
                "{\"expression\":\"기쁨\",\"voice\":\"\",\"sound\":\"\",\"line\":\"응\",\"narration\":\"\"}");
        assertThat(plain.voice()).isNull();
        assertThat(plain.narration()).isNull();
        assertThat(plain.aside()).isEqualTo("표정: 기쁨");
    }

    @Test
    void whileStreamingOnlyTheLineGoesToTheScreenAndTheTagsAreReadyBeforeIt() {
        String head = "{\"expression\":\"기쁨\",\"voice\":\"[whispers]\",\"sound\":\"\",";
        assertThat(ReplyStream.partial(head)).isNull(); // 숨긴 칸만 옴: 화면에 아무것도 안 나감
        assertThat(MateScene.voiceLine(head)).isNull(); // 말 칸 전: 아직 정하지 않음
        String mid = head + "\"line\":\"왔어? 오늘 \\\"좀\\\" 늦";
        assertThat(ReplyStream.partial(mid)).isEqualTo("왔어? 오늘 \"좀\" 늦");
        assertThat(MateScene.voiceLine(mid)).isEqualTo("[whispers]");
        assertThat(MateScene.narration(mid)).isNull();
        String tail = head + "\"line\":\"왔어?\",\"narration\":\"고개를 ";
        assertThat(ReplyStream.partial(tail)).isEqualTo("왔어?");
        assertThat(MateScene.narration(tail)).isEqualTo("고개를");
    }

    @Test
    void deliveryGoesOnEveryPieceAndTheSoundOnlyOnTheFirst() {
        VoiceStreamTest.EchoTts tts = new VoiceStreamTest.EchoTts();
        VoiceStream v = new VoiceStream(tts, "v", null, 1.0, null, VOICE, 6, c -> true);
        v.onText("알지.", "피식, 속삭임", List.of());
        v.finish("알지. 그 녀석 맞아!");
        v.await(Duration.ofSeconds(5));
        assertThat(tts.asked).extracting(s -> s.tags()).containsExactly("[chuckles] [whispers]", "[whispers]");

        // 첫 조각이 읽을 게 없으면(ㅋㅋ) 소리 태그는 다음 조각으로
        VoiceStreamTest.EchoTts laugh = new VoiceStreamTest.EchoTts();
        VoiceStream u = new VoiceStream(laugh, "v", null, 1.0, null, VOICE, 6, c -> true);
        u.onText("ㅋㅋㅋ.", "피식", List.of());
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
