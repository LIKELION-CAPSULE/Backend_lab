package com.capsule.dialogue.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.capsule.common.settings.RuntimeSettings;
import com.capsule.content.api.ContentTypes.CharacterInfo;
import com.capsule.dialogue.domain.ChatMessage;
import com.capsule.dialogue.dto.ChatInput;
import com.capsule.dialogue.dto.ChatLine;
import com.capsule.dialogue.dto.ChatOutcome;
import com.capsule.dialogue.dto.LabConfig;
import com.capsule.dialogue.dto.LlmContext;
import com.capsule.dialogue.dto.ReactionLine;
import com.capsule.dialogue.dto.TranscriptTurn;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

/** 평가 대본의 반응 턴(@IDLE 등)과 항목별 심사 점수 파싱. DB · LLM 없음 */
class EvalServiceTest {

    static final CharacterInfo CHAERIN = new CharacterInfo(2, "채린", null, List.of(), "", true, null);

    @Test
    void idleTurnCallsReactionWriterAndStaysInHistoryAsCharacterLine() {
        LabService lab = mock(LabService.class);
        SceneChatPipeline scene = mock(SceneChatPipeline.class);
        ReactionWriter reactions = mock(ReactionWriter.class);
        CharacterContents contents = mock(CharacterContents.class);
        // 정책 (v10)은 실제 객체: 메이트 설정이 없는(mock) 캐릭터라 사실 줄 없이, 결정 모델이 없어도 받기로 계속 (fail-open)
        PolicyService policy = new PolicyService(
                null, mock(com.capsule.dialogue.client.Decider.class), contents, java.time.Clock.systemUTC());
        EvalService eval = new EvalService(
                null,
                null,
                null,
                null,
                lab,
                scene,
                reactions,
                policy,
                contents,
                null,
                null,
                null,
                RuntimeSettings.fixed(YmlDefaults.DIALOGUE),
                null,
                null);
        LabConfig config = new LabConfig("민준", 3, null, null, null, null, null, null, List.of(), "EP01", null);
        LlmContext ctx = LlmContext.lab(LlmContext.EVAL, config);
        // 16 첫마디가 대본 맨 앞에 (ADR 0054): 미리 쓴 GREETING 대사, 상황 줄은 반응표의 것 (mock이라 trigger 이름)
        when(contents.next(eq(2L), eq("GREETING"), isNull(), eq(3), any(), eq("민준")))
                .thenReturn(java.util.Optional.of(new ReactionLine("왔냐.", "삐짐")));
        when(reactions.generate(
                        eq(CHAERIN), eq("IDLE"), isNull(), eq(3), eq("민준"), isNull(), any(), any(), eq(ctx), any()))
                .thenReturn(new ReactionLine("뭐 해, 조용하네.", "SMILE", "고개를 든다."));
        when(reactions.generate(
                        eq(CHAERIN), eq("AWAY"), eq(2), eq(3), eq("민준"), isNull(), any(), any(), eq(ctx), any()))
                .thenThrow(new IllegalStateException("메이트 반응에 대사가 없음"));
        when(scene.reply(any(), eq(ctx)))
                .thenReturn(ChatOutcome.of("아 그래?", "NEUTRAL", Map.of(SceneChatPipeline.ASIDE, "표정: NEUTRAL")));

        List<TranscriptTurn> transcript = eval.play(CHAERIN, config, List.of("@IDLE", "응 뭐", "@AWAY_2", "다시 왔어"), ctx);

        assertThat(transcript).hasSize(5);
        assertThat(transcript.get(0).user()).isEqualTo(EvalService.GREETING);
        assertThat(transcript.get(0).isReaction()).isTrue();
        assertThat(transcript.get(0).reply()).isEqualTo("왔냐.");
        assertThat(transcript.get(1).isReaction()).isTrue();
        assertThat(transcript.get(1).reply()).isEqualTo("뭐 해, 조용하네.");
        assertThat(transcript.get(1).narration()).isEqualTo("고개를 든다.");
        // 반응 실패는 그 턴만 남고 대본은 계속
        assertThat(transcript.get(3).error()).startsWith("반응 실패");
        assertThat(transcript.get(4).reply()).isEqualTo("아 그래?");

        // 다음 답장은 첫마디 · 메이트가 방금 건 말을 CHARACTER 줄(상황 · 표정 · 지문)로 본다
        ArgumentCaptor<ChatInput> in = ArgumentCaptor.forClass(ChatInput.class);
        verify(scene, org.mockito.Mockito.times(2)).reply(in.capture(), eq(ctx));
        assertThat(in.getAllValues().getFirst().history())
                .containsExactly(
                        new ChatLine(ChatMessage.CHARACTER, "왔냐.", "상황: GREETING\n표정: 삐짐"),
                        new ChatLine(ChatMessage.CHARACTER, "뭐 해, 조용하네.", "상황: IDLE\n표정: SMILE\n지문: 고개를 든다."));
        assertThat(in.getAllValues().getLast().history()).hasSize(4); // 실패한 반응은 히스토리에 안 남음
        assertThat(EvalService.reactionLabel("@AWAY_2")).isEqualTo("자리 비움");
        assertThat(EvalService.reactionLabel(EvalService.GREETING)).isEqualTo("연결 인사");

        // 첫마디가 없는 캐릭터면 대본 그대로
        when(contents.next(eq(2L), eq("GREETING"), isNull(), eq(3), any(), eq("민준")))
                .thenReturn(java.util.Optional.empty());
        assertThat(eval.play(CHAERIN, config, List.of("응 뭐"), ctx)).hasSize(1);
    }

    @Test
    void verdictReadsItemScoresAndAveragesWhenTotalIsMissing() {
        EvalService.Verdict v = EvalService.verdict("{\"scores\": {\"일관성\": 8, \"흐름\": 5}, \"reason\": \"좋음\"}");
        assertThat(v.total()).isEqualByComparingTo("6.5");
        assertThat(v.scores()).containsExactly(Map.entry("일관성", 8.0), Map.entry("흐름", 5.0));
        assertThat(v.reason()).isEqualTo("좋음");

        assertThat(EvalService.verdict("```json\n{\"scores\": {\"a\": 4}, \"total\": 9, \"reason\": \"x\"}\n```")
                        .total())
                .isEqualByComparingTo("9.0");
        // 옛 형식 (FakeProvider)
        assertThat(EvalService.verdict("{\"score\":7,\"reason\":\"가짜 심사\"}").scores())
                .isEmpty();
        assertThatThrownBy(() -> EvalService.verdict("{\"reason\": \"점수 없음\"}")).hasMessageContaining("심사 형식 오류");
    }

    @Test
    void verdictSalvagesFencedAndTruncatedAnswers() {
        // 2026-11-30 품질 테스트: 울타리 + reason이 토큰 한도에서 잘린 답 26건 중 3건이 "심사 실패"였다. 점수는 앞에 있으니 건진다
        EvalService.Verdict cut = EvalService.verdict(
                "```json\n{\"scores\": {\"일관성\": 8, \"흐름\": 5}, \"total\": 6, \"reason\": \"말 걸기에서 '요즘 뭐에");
        assertThat(cut.total()).isEqualByComparingTo("6.0");
        assertThat(cut.scores()).containsEntry("흐름", 5.0);
        assertThat(cut.reason()).startsWith("말 걸기에서");
        // 문자열이 막 열린 채 잘린 것
        assertThat(EvalService.verdict("{\"scores\": {\"a\": 7}, \"total\": 6, \"reason\": \"\"")
                        .total())
                .isEqualByComparingTo("6.0");
        assertThat(EvalService.verdict("{\"scores\": {\"a\": 7}, \"total\": 4, \"reason\": \"x")
                        .scores())
                .containsEntry("a", 7.0);
    }
}
