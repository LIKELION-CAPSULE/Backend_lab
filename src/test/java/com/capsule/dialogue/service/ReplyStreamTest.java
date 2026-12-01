package com.capsule.dialogue.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.capsule.dialogue.dto.ChatOutcome;
import java.util.List;
import org.junit.jupiter.api.Test;

/** 스트리밍 중인 구조화 출력(ADR 0050)에서 line 칸만. 옛 {"reply"} · 맨 글 형식은 읽지 않는다 (ADR 0054) */
class ReplyStreamTest {

    @Test
    void readsTheLineSoFarFromHalfFinishedJson() {
        assertThat(ReplyStream.partial("")).isNull();
        assertThat(ReplyStream.partial("{\"li")).isNull(); // 키가 아직 다 안 옴
        assertThat(ReplyStream.partial("{\"line\": \"")).isEmpty();
        assertThat(ReplyStream.partial("{\"line\": \"알지. 그리핀")).isEqualTo("알지. 그리핀");
        assertThat(ReplyStream.partial("{\"line\":\"알지.\",\"narration\":\"고")).isEqualTo("알지.");
        // 표정 · 목소리 칸이 먼저 온다 (스키마 순서). 말 칸 전엔 아무것도 없다
        assertThat(ReplyStream.partial("{\"expression\":\"경멸\",\"line\":\"흥")).isEqualTo("흥");
        assertThat(ReplyStream.partial("{\"expression\":\"경멸\"")).isNull();
        // 값 글 속의 "line"은 칸 이름이 아니다
        assertThat(ReplyStream.partial("{\"narration\":\"\\\"line\\\" 어쩌고\",\"line\":\"응"))
                .isEqualTo("응");
    }

    @Test
    void escapesAreDecodedAndAHalfEscapeWaits() {
        assertThat(ReplyStream.partial("{\"line\":\"그 이름 \\\"볼드모트\\\"는")).isEqualTo("그 이름 \"볼드모트\"는");
        // 줄바꿈 · 앞뒤 공백은 최종 답과 같은 정리 (다르면 음성 조각 자리가 어긋난다)
        assertThat(ReplyStream.partial("{\"line\":\"줄\\n바꿈")).isEqualTo("줄 바꿈");
        assertThat(ReplyStream.partial("{\"line\":\"끝에 \\")).isEqualTo("끝에");
        assertThat(ReplyStream.partial("{\"line\":\"\\uAC00\\uAC")).isEqualTo("가");
    }

    @Test
    void writtenWordsAreKeptAsIs() {
        // 모델이 쓴 말은 고치지 않는다 (v9: 첫머리 "…" 떼기를 걷어 냄). 스트리밍과 최종 답이 같은 글
        assertThat(ReplyStream.partial("{\"line\":\"…")).isEqualTo("…");
        assertThat(ReplyStream.partial("{\"line\":\"…왔냐. …늦었잖아")).isEqualTo("…왔냐. …늦었잖아");
        assertThat(MateScene.parse("{\"line\":\"…왔냐.\",\"narration\":\"\"}").line())
                .isEqualTo("…왔냐.");
    }

    @Test
    void plainTextIsNotALineButCodeFencesAreStripped() {
        // 글만 쓰는 답 · 옛 {"reply"} 형식은 대사가 아니다: 화면에 아무것도 안 나가고 끝난 뒤 대체 대사로 (MateScene.reply)
        assertThat(ReplyStream.partial("흥, 그 정도는")).isNull();
        assertThat(ReplyStream.partial("{\"reply\":\"흥")).isNull();
        assertThat(ReplyStream.partial("{")).isNull();
        assertThat(ReplyStream.partial("```json\n{\"line\":\"응")).isEqualTo("응");
        assertThat(ReplyStream.partial("```json\n")).isNull();
    }

    @Test
    void twoCandidatesStreamOnlyTheFirstAndTellWhenItIsDone() {
        // 후보 둘 {a, b} (ADR 0057): 화면 · 음성에 흘리는 건 a의 문장만. b가 시작되기 전엔 a가 다 안 온 것
        String aOnly = "{\"a\":{\"lines\":[{\"expression\":\"웃음\",\"line\":\"왔냐.\"}],\"narration\":\"\"}";
        assertThat(ReplyStream.partial(aOnly)).isEqualTo("왔냐.");
        // a의 지문 칸이 시작되면 문장은 다 온 것 (지문이 끝나길 기다리지 않아 첫 소리가 빠르다). 문장이 오는 중이면 아직
        assertThat(ReplyStream.firstDone(aOnly)).isTrue();
        assertThat(ReplyStream.firstDone("{\"a\":{\"lines\":[{\"expression\":\"웃음\",\"line\":\"왔냐.\"}]"))
                .isFalse();
        String both = aOnly + ",\"b\":{\"lines\":[{\"expression\":\"삐짐\",\"line\":\"늦었네";
        assertThat(ReplyStream.firstDone(both)).isTrue();
        assertThat(ReplyStream.lines(both)).containsExactly(new ChatOutcome.Line("웃음", "왔냐."));
        assertThat(MateScene.narration(both)).isNull(); // a의 지문(빈 칸)이지 b의 것이 아니다
        // 값 글 속의 "a" · "b"는 칸이 아니다
        assertThat(ReplyStream.firstDone("{\"a\":{\"lines\":[{\"expression\":\"웃음\",\"line\":\"\\\"b\\\": 뭐\"}]"))
                .isFalse();
        // 후보 하나(반응 · 옛 모양)는 그대로
        assertThat(ReplyStream.partial("{\"lines\":[{\"expression\":\"웃음\",\"line\":\"응\""))
                .isEqualTo("응");
        assertThat(ReplyStream.firstDone("{\"lines\":[{\"expression\":\"웃음\",\"line\":\"응\""))
                .isFalse();
        // 최종 답: a가 기본, 둘 다 읽을 수 있다. b가 잘렸으면 a만
        String done = both + "\"}],\"narration\":\"\"}}";
        assertThat(MateScene.reply(new com.capsule.dialogue.client.Llm.Result(done, null, null, 0, "end_turn", false))
                        .line())
                .isEqualTo("왔냐.");
        assertThat(MateScene.candidates(
                        new com.capsule.dialogue.client.Llm.Result(done, null, null, 0, "end_turn", false)))
                .extracting(MateScene.Reply::line)
                .containsExactly("왔냐.", "늦었네");
        assertThat(MateScene.candidates(
                        new com.capsule.dialogue.client.Llm.Result(both, null, null, 0, "max_tokens", false)))
                .extracting(MateScene.Reply::line)
                .containsExactly("왔냐.");
    }

    @Test
    void sentencesStreamWithTheirOwnFaceAndJoinWithASpace() {
        String two = "{\"lines\":[{\"expression\":\"웃음\",\"line\":\"왔냐.\"},{\"expression\":\"삐짐\",\"line\":\"늦었잖";
        assertThat(ReplyStream.lines(two))
                .containsExactly(new ChatOutcome.Line("웃음", "왔냐."), new ChatOutcome.Line("삐짐", "늦었잖"));
        assertThat(ReplyStream.partial(two)).isEqualTo("왔냐. 늦었잖");
        // 다음 문장의 표정만 왔고 말은 아직: 글은 그대로
        assertThat(ReplyStream.partial("{\"lines\":[{\"expression\":\"웃음\",\"line\":\"왔냐.\"},{\"expression\":\"삐짐\""))
                .isEqualTo("왔냐.");
        // 자리 → 그 문장의 표정 ("왔냐. " 다음부터 둘째 문장)
        List<ChatOutcome.Line> lines = ReplyStream.lines(two);
        assertThat(ReplyStream.faceAt(lines, 0)).isEqualTo("웃음");
        assertThat(ReplyStream.faceAt(lines, 3)).isEqualTo("웃음");
        assertThat(ReplyStream.faceAt(lines, 4)).isEqualTo("삐짐");
        // 최종 답도 같은 문장 · 표정 (MateScene.reply)
        MateScene.Reply done = MateScene.parse(
                "{\"lines\":[{\"expression\":\"웃음\",\"line\":\"왔냐.\"},{\"expression\":\"\",\"line\":\"  \"},"
                        + "{\"expression\":\"삐짐\",\"line\":\"늦었잖아.\"}],\"narration\":\"\"}");
        assertThat(done.sentences())
                .containsExactly(new ChatOutcome.Line("웃음", "왔냐."), new ChatOutcome.Line("삐짐", "늦었잖아."));
        assertThat(done.line()).isEqualTo("왔냐. 늦었잖아.");
        assertThat(done.emotion()).isEqualTo("웃음");
        assertThat(done.aside()).isEqualTo("표정: 웃음");

        // "…"뿐인 문장도 모델이 쓴 문장이라 그대로: 스트리밍과 최종 답이 같은 문장 · 표정
        String dots = "{\"lines\":[{\"expression\":\"웃음\",\"line\":\"…\"},{\"expression\":\"삐짐\",\"line\":\"…그래.\"}],"
                + "\"narration\":\"\"}";
        List<ChatOutcome.Line> both = List.of(new ChatOutcome.Line("웃음", "…"), new ChatOutcome.Line("삐짐", "…그래."));
        assertThat(ReplyStream.lines(dots)).isEqualTo(both);
        assertThat(MateScene.parse(dots).sentences()).isEqualTo(both);
        // 말이 하나도 없는 답은 문장이 없다: 부르는 쪽(SceneChatPipeline)이 대체 대사로
        assertThat(MateScene.parse("{\"lines\":[{\"expression\":\"웃음\",\"line\":\"  \"}],\"narration\":\"\"}")
                        .sentences())
                .isEmpty();
        // *지문*뿐인 문장은 빼고, 섞인 지문은 문장마다 뗀다
        assertThat(MateScene.spokenLines(
                        List.of(new ChatOutcome.Line("웃음", "*웃음*"), new ChatOutcome.Line("삐짐", "*한숨* 몰라."))))
                .containsExactly(new ChatOutcome.Line("삐짐", "몰라."));
    }
}
