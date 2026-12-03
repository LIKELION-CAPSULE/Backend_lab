package com.capsule.dialogue.controller;

import com.capsule.common.config.ApiTags;
import com.capsule.common.error.ApiException;
import com.capsule.common.error.CommonErrorCode;
import com.capsule.common.error.ErrorResponse;
import com.capsule.common.response.ApiResponse;
import com.capsule.common.security.LoginUser;
import com.capsule.dialogue.api.DialogueEvents;
import com.capsule.dialogue.dto.ChatOutcome;
import com.capsule.dialogue.dto.MessageRequest;
import com.capsule.dialogue.dto.MessageResponse;
import com.capsule.dialogue.dto.ReactionRequest;
import com.capsule.dialogue.dto.ReactionResponse;
import com.capsule.dialogue.service.DialogueService;
import com.capsule.dialogue.service.VoiceStream;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.io.IOException;
import java.time.Duration;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

@RestController
@RequestMapping("/api/connections/{connectionId}") // 2026-11-23 /api/sessions → /api/connections
@Tag(name = ApiTags.DIALOGUE)
@RequiredArgsConstructor
public class DialogueController {

    private static final Logger log = LoggerFactory.getLogger(DialogueController.class);
    private static final ExecutorService STREAMS = Executors.newVirtualThreadPerTaskExecutor();
    /** LLM 끝까지(http-timeout 30초) + 남은 음성(capsule.tts.wait-after-done 30초)보다 넉넉히. 앞단 프록시가 이보다 짧으면 먼저 끊긴다 */
    private static final Duration STREAM_TIMEOUT = Duration.ofSeconds(90);

    private final DialogueService dialogue;
    private final org.springframework.context.ApplicationEventPublisher events;

    @Operation(summary = "19. 상태 반응 받기", description = "eventId로 캐릭터 대사(LLM) + 감정 + 감정에 맞는 모션 · 표정 받기 (명세: api.md 19)")
    @PostMapping("/events/{eventId}/reaction")
    public ApiResponse<ReactionResponse> react(
            @LoginUser long userId,
            @PathVariable("connectionId") long sessionId,
            @PathVariable long eventId,
            @Valid @RequestBody ReactionRequest request) {
        return ApiResponse.ok(
                dialogue.react(userId, sessionId, eventId, request.requestId(), request.intensity(), request.tts()));
    }

    @Operation(summary = "20. 메시지 전송", description = "대화 → 캐릭터별 답장 + 감정 모션 · 표정 + 바뀐 호감도 (TTS 선택) (명세: api.md 20)")
    @PostMapping("/messages")
    public ApiResponse<MessageResponse> send(
            @LoginUser long userId,
            @PathVariable("connectionId") long sessionId,
            @Valid @RequestBody MessageRequest request) {
        return ApiResponse.ok(dialogue.send(userId, sessionId, request));
    }

    @Operation(
            summary = "28. 메시지 전송 (스트리밍)",
            description =
                    "20과 같은 대화를 SSE로: 답장 글이 생길 때마다 reply {content, narration}, 끝나면 done (20 응답 전체), 스트림 도중 오류는 error (명세: api.md 28)")
    @PostMapping("/messages/stream")
    public SseEmitter stream(
            @LoginUser long userId,
            @PathVariable("connectionId") long sessionId,
            @Valid @RequestBody MessageRequest request) {
        // 검증 · 재전송 · 속도 제한은 스트림을 열기 전에: 여기서 난 오류는 보통 JSON 에러 응답 (명세 28)
        // 음성(명세 28 '음성'): tts + voiceEnabled + 크레딧이면 켠다. 아니면 글만 (에러 아님)
        DialogueService.Accepted accepted = dialogue.withVoice(dialogue.accept(userId, sessionId, request));
        SseEmitter emitter = new SseEmitter(STREAM_TIMEOUT.toMillis());
        emitter.onTimeout(emitter::complete); // 이미 연 SSE에 에러 JSON을 쓰려 하지 않게
        STREAMS.execute(() -> {
            VoiceStream voice = null;
            boolean voiceBroken = false;
            try {
                if (accepted.voice()) {
                    try {
                        voice = dialogue.voiceStream(accepted, chunk -> send(emitter, "audio", chunk));
                    } catch (RuntimeException e) {
                        // 음성 설정 · 목소리 조회가 실패해도 글 답장은 낸다. 깎인 보이스 몫은 아래에서 돌려준다
                        log.warn("음성 열기 실패, 이번 턴은 글만", e);
                        voiceBroken = true;
                    }
                }
                VoiceStream speaking = voice;
                MessageResponse done = dialogue.reply(accepted, part -> {
                    send(emitter, "reply", part);
                    // 문장이 끝나는 대로 음성으로. 지문은 읽지 않는다
                    if (speaking != null && !part.content().isEmpty())
                        speaking.onText(part.content(), part.voice(), part.lines());
                });
                send(emitter, "done", done);
                if (voice != null && done.voice()) {
                    // 남은 글(대체 · 거절 대사는 전부)을 음성으로 보내고, 다 보내면 audio_end
                    if (done.fallback()) voice.finishInstead(done.content());
                    else
                        voice.finish(
                                done.content(),
                                done.lines().stream()
                                        .map(l -> new ChatOutcome.Line(l.emotion(), l.content()))
                                        .toList());
                    audioEnd(emitter, accepted, voice.await(dialogue.voiceWait()));
                } else if (voiceBroken && done.voice()) {
                    audioEnd(emitter, accepted, new VoiceStream.AudioEnd(0, false));
                } else if (voice != null) {
                    voice.cancel(); // 먼저 온 같은 요청의 답장으로 바뀜: 이 글의 음성은 보내지 않는다 (명세 28: voice false면 audio_end 없음)
                }
            } catch (ApiException e) {
                if (voice != null) voice.cancel(); // error 뒤로 audio가 오지 않게 (명세 28 '음성')
                send(emitter, "error", ErrorResponse.of(e));
            } catch (RuntimeException e) {
                if (voice != null) voice.cancel();
                log.error("스트리밍 답장 실패", e);
                events.publishEvent(new DialogueEvents.ReplyFailed("stream", e));
                send(emitter, "error", ErrorResponse.of(CommonErrorCode.INTERNAL_ERROR));
            } finally {
                emitter.complete();
            }
        });
        return emitter;
    }

    /** audio_end를 보내고, 음성이 끝까지 못 나갔으면 보이스 몫을 돌려준다 (명세 28 '음성') */
    private void audioEnd(SseEmitter emitter, DialogueService.Accepted accepted, VoiceStream.AudioEnd end) {
        send(emitter, "audio_end", end);
        try {
            dialogue.refundVoiceIfCut(accepted, end);
        } catch (RuntimeException e) {
            log.error("보이스 환불 실패 (사용자에게 보낸 글 · 음성은 그대로)", e);
            events.publishEvent(new DialogueEvents.ReplyFailed("refund", e));
        }
    }

    /**
     * 사용자가 창을 닫아 연결이 끊겨도 답장은 끝까지 만들어 저장한다 (같은 requestId로 다시 보내면 받음)
     *
     * @return 보냈으면 true. 스트림이 닫혔으면 false (음성은 이걸 보고 멈춘다)
     */
    private static boolean send(SseEmitter emitter, String event, Object data) {
        // 음성 조각은 다른 스레드에서 오므로 한 번에 한 이벤트만 쓴다 (SseEmitter는 동시 쓰기에 안전하지 않음)
        synchronized (emitter) {
            return sendNow(emitter, event, data);
        }
    }

    private static boolean sendNow(SseEmitter emitter, String event, Object data) {
        try {
            emitter.send(SseEmitter.event().name(event).data(data, MediaType.APPLICATION_JSON));
            return true;
        } catch (IOException | IllegalStateException e) {
            log.debug("스트림이 이미 닫힘 ({}): {}", event, e.toString());
            return false;
        }
    }
}
