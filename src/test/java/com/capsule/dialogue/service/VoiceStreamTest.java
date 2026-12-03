package com.capsule.dialogue.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.capsule.content.api.ContentTypes.ExpressionRef;
import com.capsule.dialogue.client.TtsClient;
import com.capsule.dialogue.dto.ChatOutcome;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Base64;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import org.junit.jupiter.api.Test;

/** 한 답장의 음성: 조각 순서 = seq 순서, 실패하면 그 뒤는 안 보냄 (ADR 0034) */
class VoiceStreamTest {

    final List<VoiceStream.AudioChunk> sent = new CopyOnWriteArrayList<>();

    /** 받은 글을 그대로 바이트로 돌려주는 TTS. 앞 조각은 일부러 늦게 끝낸다 (순서가 지켜지는지) */
    static class EchoTts implements TtsClient {
        final List<Speech> asked = new CopyOnWriteArrayList<>();

        @Override
        public String name() {
            return "echo";
        }

        @Override
        public void speak(Speech speech, Consumer<byte[]> onChunk) {
            asked.add(speech);
            if (asked.size() == 1) sleep(100);
            byte[] all = speech.text().getBytes(StandardCharsets.UTF_8);
            onChunk.accept(all);
        }
    }

    @Test
    void piecesAreSpokenInOrderWithSeq() {
        EchoTts tts = new EchoTts();
        VoiceStream v = new VoiceStream(tts, "coral", 1.0, null, 6, sent::add);

        v.onText("알지.");
        v.onText("알지. 그리핀도르 그 녀석!");
        v.onText("알지. 그리핀도르 그 녀석! 퀴디치");
        v.finish("알지. 그리핀도르 그 녀석! 퀴디치에서 맨날 붙는 애.");

        VoiceStream.AudioEnd end = v.await(Duration.ofSeconds(5));
        assertThat(end.complete()).isTrue();
        assertThat(end.chunks()).isEqualTo(3);
        assertThat(sent).extracting(VoiceStream.AudioChunk::seq).containsExactly(0, 1, 2);
        assertThat(sent)
                .extracting(c -> new String(Base64.getDecoder().decode(c.data()), StandardCharsets.UTF_8))
                .containsExactly("알지.", "그리핀도르 그 녀석!", "퀴디치에서 맨날 붙는 애.");
        assertThat(tts.asked).allSatisfy(s -> assertThat(s.voice()).isEqualTo("coral"));
    }

    @Test
    void eachPieceCarriesTheFaceOfItsSentence() {
        VoiceStream v = new VoiceStream(new EchoTts(), "coral", 1.0, null, 6, sent::add)
                .faces(e -> new ExpressionRef(e, e + ".exp3.json"));
        // 스트리밍 중: 첫 문장만 끝남. 최종: 둘째 문장은 다른 표정
        v.onText("알지. 그리", null, List.of(new ChatOutcome.Line("웃음", "알지."), new ChatOutcome.Line("삐짐", "그리")));
        v.finish(
                "알지. 그리핀도르 그 녀석!",
                List.of(new ChatOutcome.Line("웃음", "알지."), new ChatOutcome.Line("삐짐", "그리핀도르 그 녀석!")));
        v.await(Duration.ofSeconds(5));
        assertThat(sent).extracting(c -> c.expression().name()).containsExactly("웃음", "삐짐");

        // 마침표 없는 문장도 제 조각 · 제 표정 (문장 사이를 줄바꿈으로 자른다)
        sent.clear();
        EchoTts tts = new EchoTts();
        VoiceStream u = new VoiceStream(tts, "coral", 1.0, null, 6, sent::add)
                .faces(e -> new ExpressionRef(e, e + ".exp3.json"));
        List<ChatOutcome.Line> lines = List.of(new ChatOutcome.Line("웃음", "그래"), new ChatOutcome.Line("삐짐", "진짜 그랬어?"));
        u.onText("그래 진짜", null, List.of(lines.get(0), new ChatOutcome.Line("삐짐", "진짜")));
        u.finish("그래 진짜 그랬어?", lines);
        u.await(Duration.ofSeconds(5));
        assertThat(tts.asked).extracting(TtsClient.Speech::text).containsExactly("그래", "진짜 그랬어?");
        assertThat(sent).extracting(c -> c.expression().name()).containsExactly("웃음", "삐짐");
    }

    @Test
    void failureStopsTheRestAndEndIsIncomplete() {
        TtsClient failing = new TtsClient() {
            int n;

            @Override
            public String name() {
                return "failing";
            }

            @Override
            public void speak(Speech speech, Consumer<byte[]> onChunk) {
                if (++n == 2 || n == 3) throw new IllegalStateException("TTS 실패"); // 둘째 조각: 다시 불러도 실패
                onChunk.accept(new byte[] {1});
            }
        };
        VoiceStream v = new VoiceStream(failing, "coral", 1.0, null, 6, sent::add);
        v.finish("하나. 둘. 셋.");
        v.onText(null);

        VoiceStream.AudioEnd end = v.await(Duration.ofSeconds(5));
        assertThat(end.complete()).isFalse();
        assertThat(sent).hasSize(1);
    }

    @Test
    void tooSlowIsIncompleteAndLateChunksAreDropped() throws Exception {
        CountDownLatch release = new CountDownLatch(1);
        TtsClient slow = new TtsClient() {
            @Override
            public String name() {
                return "slow";
            }

            @Override
            public void speak(Speech speech, Consumer<byte[]> onChunk) {
                try {
                    release.await(5, TimeUnit.SECONDS);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
                onChunk.accept(new byte[] {1});
            }
        };
        VoiceStream v = new VoiceStream(slow, "coral", 1.0, null, 6, sent::add);
        v.finish("늦는 말.");

        assertThat(v.await(Duration.ofMillis(100)).complete()).isFalse();
        release.countDown();
        Thread.sleep(200);
        assertThat(sent).isEmpty(); // audio_end 뒤에 audio가 오지 않게
    }

    @Test
    void cancelOrAClosedStreamStopsTheRestWithoutCallingTts() {
        EchoTts tts = new EchoTts();
        // 받는 쪽이 첫 조각에서 끊김 → 남은 조각은 TTS도 부르지 않는다 (비용)
        VoiceStream v = new VoiceStream(tts, "coral", 1.0, null, 6, chunk -> false);
        v.finish("하나. 둘. 셋.");
        assertThat(v.await(Duration.ofSeconds(5)).complete()).isFalse();
        assertThat(tts.asked).hasSize(1);

        EchoTts tts2 = new EchoTts();
        VoiceStream cancelled = new VoiceStream(tts2, "coral", 1.0, null, 6, sent::add);
        cancelled.cancel();
        cancelled.finish("하나. 둘.");
        assertThat(cancelled.await(Duration.ofSeconds(5))).isEqualTo(new VoiceStream.AudioEnd(0, false));
        assertThat(tts2.asked).isEmpty();
        assertThat(sent).isEmpty();
    }

    @Test
    void ttsGetsTheCleanedTextAndSkipsPiecesWithNothingToSay() {
        EchoTts tts = new EchoTts();
        VoiceStream v = new VoiceStream(tts, "coral", 1.0, null, 6, sent::add);
        v.finish("(한숨) 또 틀렸어?! ㅋㅋㅋ. 다시 해 보자~");

        assertThat(v.await(Duration.ofSeconds(5)).complete()).isTrue();
        assertThat(tts.asked).extracting(TtsClient.Speech::text).containsExactly("또 틀렸어?!", "다시 해 보자");
        assertThat(sent).extracting(VoiceStream.AudioChunk::seq).containsExactly(0, 1); // 건너뛴 조각은 seq를 쓰지 않음
    }

    @Test
    void aStageDirectionInALineDoesNotDropTheLastSentence() {
        // 문장에 *지문*이 섞이면 최종 문장(done.lines)은 지문을 뗀다. 흘려 받는 글도 같게 잘라야 마지막 문장이 빠지지 않는다
        EchoTts tts = new EchoTts();
        VoiceStream v = new VoiceStream(tts, "coral", 1.0, null, 6, sent::add);
        ChatOutcome.Line first = new ChatOutcome.Line("웃음", "*끄덕이며* 응, 알았어.");
        v.onText("", null, List.of(first, new ChatOutcome.Line("웃음", "내일")));
        v.finish(
                "응, 알았어. 내일 보자!", List.of(new ChatOutcome.Line("웃음", "응, 알았어."), new ChatOutcome.Line("웃음", "내일 보자!")));

        assertThat(v.await(Duration.ofSeconds(5)).complete()).isTrue();
        assertThat(tts.asked).extracting(TtsClient.Speech::text).containsExactly("응, 알았어.", "내일 보자!");
    }

    @Test
    void aPieceIsRetriedOnceBeforeGivingUp() {
        // 일시 오류 한 번에 남은 조각이 전부 무음이 되지 않게: 같은 조각을 한 번 다시 부른다
        EchoTts flaky = new EchoTts() {
            int calls;

            @Override
            public void speak(Speech speech, Consumer<byte[]> onChunk) {
                if (calls++ == 0) throw new IllegalStateException("429");
                super.speak(speech, onChunk);
            }
        };
        VoiceStream v = new VoiceStream(flaky, "coral", 1.0, null, 6, sent::add);
        v.finish("하나. 둘.");

        assertThat(v.await(Duration.ofSeconds(5))).isEqualTo(new VoiceStream.AudioEnd(2, true));
    }

    @Test
    void aClosedStreamStopsReadingTheProvider() {
        // 받는 쪽이 끊기면 공급자 응답을 끝까지 받지 않는다 (동시 요청 자리 · 비용)
        int[] given = {0};
        TtsClient chatty = new EchoTts() {
            @Override
            public void speak(Speech speech, Consumer<byte[]> onChunk) {
                for (int i = 0; i < 10; i++) {
                    given[0]++;
                    onChunk.accept(new byte[] {1});
                }
            }
        };
        VoiceStream v = new VoiceStream(chatty, "coral", 1.0, null, 6, chunk -> false);
        v.finish("하나.");

        assertThat(v.await(Duration.ofSeconds(5)).complete()).isFalse();
        assertThat(given[0]).isEqualTo(1);
    }

    static void sleep(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
