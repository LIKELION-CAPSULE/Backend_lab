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
        assertThat(ReplyStream.partial("{\"line\":\"줄\\n바꿈")).isEqualTo("줄\n바꿈");
        assertThat(ReplyStream.partial("{\"line\":\"끝에 \\")).isEqualTo("끝에 ");
        assertThat(ReplyStream.partial("{\"line\":\"\\uAC00\\uAC")).isEqualTo("가");
    }

    @Test
    void leadingEllipsisIsDroppedLikeTheFinalReply() {
        // 첫머리 "…"는 최종 답(MateScene.fromJson)처럼 뗀다: 화면에 떴다 사라지지 않게. 중간 "…"는 그대로
        assertThat(ReplyStream.partial("{\"line\":\"…")).isEmpty();
        assertThat(ReplyStream.partial("{\"line\":\"… 왔냐. …늦었잖아")).isEqualTo("왔냐. …늦었잖아");
        assertThat(ReplyStream.partial("{\"line\":\"...왔냐")).isEqualTo("왔냐");
        assertThat(MateScene.parse("{\"line\":\"…왔냐.\",\"narration\":\"\"}").line())
                .isEqualTo("왔냐.");
        assertThat(MateScene.parse("{\"line\":\"…\",\"narration\":\"\"}").line())
                .isEqualTo("…"); // "…"뿐이면 그대로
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
    void sentencesStreamWithTheirOwnFaceAndJoinWithASpace() {
        String two = "{\"lines\":[{\"expression\":\"웃음\",\"line\":\"…왔냐.\"},{\"expression\":\"삐짐\",\"line\":\"늦었잖";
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
                "{\"lines\":[{\"expression\":\"웃음\",\"line\":\"…왔냐.\"},{\"expression\":\"\",\"line\":\"  \"},"
                        + "{\"expression\":\"삐짐\",\"line\":\"늦었잖아.\"}],\"narration\":\"\"}");
        assertThat(done.sentences())
                .containsExactly(new ChatOutcome.Line("웃음", "왔냐."), new ChatOutcome.Line("삐짐", "늦었잖아."));
        assertThat(done.line()).isEqualTo("왔냐. 늦었잖아.");
        assertThat(done.emotion()).isEqualTo("웃음");
        assertThat(done.aside()).isEqualTo("표정: 웃음");
    }
}
