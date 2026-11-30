package com.capsule.dialogue.service;

import com.capsule.dialogue.client.TtsClient;
import com.capsule.dialogue.client.TtsClient.Speech;
import com.capsule.dialogue.dto.CharacterContent;
import java.time.Duration;
import java.util.Base64;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.function.Predicate;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * 한 답장의 음성 (api.md 28 '음성', ADR 0034). 글이 오는 대로 조각을 잘라 TTS에 넘기고, 받은 음성을 순서대로 sink에 보낸다.
 * 조각은 한 줄로(앞 조각이 끝나야 다음) 처리해 seq 순서 = 재생 순서.
 * 닫히면(실패 · 취소 · 기다림 초과) 더 보내지 않는다: "닫혔는지 보기 → seq → 보내기"를 잠금 하나로 묶어 audio_end 뒤에 audio가 오지 않게
 */
public class VoiceStream {

    private static final Logger log = LoggerFactory.getLogger(VoiceStream.class);
    private static final ExecutorService THREADS = Executors.newVirtualThreadPerTaskExecutor();

    /** SSE audio 이벤트 data */
    public record AudioChunk(int seq, String format, String data) {}

    /** SSE audio_end 이벤트 data */
    public record AudioEnd(int chunks, boolean complete) {}

    private final TtsClient tts;
    private final String voice;
    private final String model;
    private final double speed;
    private final String instructions;
    private final CharacterContent.Voice tags;
    /** 이 답의 목소리 태그 (처음 온 '목소리:' 줄로 한 번 정한다). this 안에서만 */
    private CharacterContent.Voice.Picked picked = CharacterContent.Voice.Picked.NONE;

    private boolean tagsPicked;
    private boolean firstPiece = true;
    private final TtsSegmenter segmenter;
    /** 조각 보내기. false면 보내지 못함(연결이 끊김 등) → 음성을 멈춘다 */
    private final Predicate<AudioChunk> sink;

    /** 보내기 잠금: closed · failed · seq는 이 잠금 안에서만 */
    private final Object sendLock = new Object();

    private boolean closed;
    private boolean failed;
    private int seq;
    /** 몇 번째 글인지 (finishInstead가 올림). 줄 서 있던 조각이 옛 글이면 만들지 않는다. sendLock · this 안에서만 바꾼다 */
    private volatile int generation;

    private CompletableFuture<Void> tail = CompletableFuture.completedFuture(null);

    public VoiceStream(
            TtsClient tts,
            String voice,
            double speed,
            String instructions,
            int firstClauseMin,
            Predicate<AudioChunk> sink) {
        this(tts, voice, null, speed, instructions, firstClauseMin, sink);
    }

    /** @param model 메이트 목소리의 모델 (ADR 0036). null이면 운영 설정 */
    public VoiceStream(
            TtsClient tts,
            String voice,
            String model,
            double speed,
            String instructions,
            int firstClauseMin,
            Predicate<AudioChunk> sink) {
        this(tts, voice, model, speed, instructions, CharacterContent.Voice.NONE, firstClauseMin, sink);
    }

    /** @param tags 메이트의 목소리 태그 (ADR 0045). 답의 '목소리:' 줄 이름을 여기서 찾는다 */
    public VoiceStream(
            TtsClient tts,
            String voice,
            String model,
            double speed,
            String instructions,
            CharacterContent.Voice tags,
            int firstClauseMin,
            Predicate<AudioChunk> sink) {
        this.tags = tags;
        this.tts = tts;
        this.voice = voice;
        this.model = model;
        this.speed = speed;
        this.instructions = instructions;
        this.segmenter = new TtsSegmenter(firstClauseMin);
        this.sink = sink;
    }

    /** 지금까지의 답장 글 전체 (28 reply). 끝난 문장이 있으면 음성으로 넘긴다 */
    public synchronized void onText(String soFar) {
        for (String piece : segmenter.feed(soFar)) enqueue(piece);
    }

    /** @param voiceLine 답의 '목소리:' 줄 (ADR 0045). 표정 줄처럼 말보다 먼저 온다. 없으면 null(태그 없음) */
    public synchronized void onText(String soFar, String voiceLine) {
        // 대사가 처음 온 때 한 번 정한다: 목소리 줄이 대사 뒤에 오면(순서를 어김) 한 답 안에서 말투가 바뀌지 않게 태그 없음
        if (!tagsPicked) {
            picked = tags.pick(voiceLine);
            tagsPicked = true;
        }
        onText(soFar);
    }

    /** 최종 답장(done.content): 남은 글을 넘긴다. 대체 대사 · 거절 대사처럼 reply 없이 온 글도 여기서 전부 */
    public synchronized void finish(String finalText) {
        for (String piece : segmenter.flush(finalText)) enqueue(piece);
    }

    /**
     * 흘러온 답이 실패해 대체 대사로 바뀌었을 때: 대체 대사를 처음부터 읽는다. 안 그러면 이미 읽은 글자 수만큼 건너뛰어
     * "원래 답 앞부분 + 대체 대사 중간 이후"가 됐다. 아직 안 만든(줄 서 있던) 원래 답 조각은 버린다. 이미 보낸 조각은 되돌릴 수 없다
     */
    public synchronized void finishInstead(String fallbackText) {
        synchronized (sendLock) {
            generation++;
        }
        picked = CharacterContent.Voice.Picked.NONE; // 원래 답이 고른 목소리는 대체 대사에 맞지 않는다
        tagsPicked = true;
        segmenter.restart();
        finish(fallbackText);
    }

    /** 멈춘다 (오류 · 다른 답장으로 바뀜). 이미 보내는 중인 조각도 더 보내지 않는다 */
    public void cancel() {
        synchronized (sendLock) {
            closed = true;
            failed = true;
        }
    }

    /** 남은 음성을 다 보낼 때까지 기다린다 (최대 wait). 그 뒤로는 닫혀 더 보내지 않는다. 다 보냈으면 complete=true */
    public AudioEnd await(Duration wait) {
        CompletableFuture<Void> last;
        synchronized (this) {
            last = tail;
        }
        boolean done = true;
        try {
            last.get(wait.toMillis(), TimeUnit.MILLISECONDS);
        } catch (Exception e) {
            log.info("음성을 {} 안에 다 못 보냄: {}", wait, e.toString());
            done = false;
        }
        synchronized (sendLock) {
            closed = true;
            return new AudioEnd(seq, done && !failed);
        }
    }

    private void enqueue(String piece) {
        String spoken = SpeechText.clean(piece); // 지문 · 이모지 · ㅋㅋ 등은 음성에서만 뺀다 (글은 그대로)
        if (spoken == null) return; // 읽을 게 없는 조각은 첫 조각(소리 태그)을 쓰지 않는다
        int round = generation;
        // 말투는 모든 문장 앞, 소리(피식 · 한숨)는 첫 문장 앞만
        String t = ((firstPiece ? picked.sound() : "") + " " + picked.delivery()).strip();
        firstPiece = false;
        String pieceTags = t.isEmpty() ? null : t;
        tail = tail.thenRunAsync(() -> speak(spoken, round, pieceTags), THREADS);
    }

    /** @param spoken 읽기용으로 다듬은 조각 */
    private void speak(String spoken, int round, String pieceTags) {
        synchronized (sendLock) {
            if (closed) return; // 남은 조각은 TTS를 부르지 않는다 (비용)
            if (round != generation) return; // 대체 대사로 바뀌기 전에 줄 서 있던 원래 답 조각은 버린다
        }
        try {
            tts.speak(new Speech(spoken, voice, speed, instructions, model, pieceTags), this::send);
        } catch (RuntimeException e) {
            synchronized (sendLock) {
                failed = true;
                closed = true;
            }
            log.warn("음성 만들기 실패 ({}): {}", tts.name(), e.toString());
        }
    }

    private void send(byte[] bytes) {
        if (bytes.length == 0) return;
        String data = Base64.getEncoder().encodeToString(bytes);
        synchronized (sendLock) {
            if (closed) return;
            if (!sink.test(new AudioChunk(seq, TtsClient.FORMAT, data))) {
                // 받을 사람이 없다 (연결 끊김): 남은 음성은 만들지 않는다
                closed = true;
                failed = true;
                return;
            }
            seq++;
        }
    }
}
