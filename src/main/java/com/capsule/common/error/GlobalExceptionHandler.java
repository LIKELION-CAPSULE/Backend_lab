package com.capsule.common.error;

import com.capsule.common.web.RequestBodyLimitFilter;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

@RestControllerAdvice
public class GlobalExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    /** 검증 애너테이션의 message를 명세 에러 코드로 쓴다. 예: @NotBlank(message = "INVALID_EMAIL") */
    private static final Pattern ERROR_CODE = Pattern.compile("[A-Z][A-Z0-9_]*");

    @ExceptionHandler(ApiException.class)
    public ResponseEntity<ErrorResponse> api(ApiException e) {
        return ResponseEntity.status(e.status()).body(ErrorResponse.of(e));
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ErrorResponse> invalid(MethodArgumentNotValidException e) {
        String code = e.getBindingResult().getAllErrors().stream()
                .map(error -> error.getDefaultMessage())
                .filter(m -> m != null && ERROR_CODE.matcher(m).matches())
                .findFirst()
                .orElse(CommonErrorCode.INVALID_REQUEST.code());
        return ResponseEntity.badRequest().body(ErrorResponse.of(code));
    }

    @ExceptionHandler({HttpMessageNotReadableException.class, MethodArgumentTypeMismatchException.class})
    public ResponseEntity<ErrorResponse> unreadable(Exception e) {
        // 길이 없이(chunked) 온 본문이 상한을 넘어 읽다가 끊김 (RequestBodyLimitFilter)
        for (Throwable t = e; t != null; t = t.getCause()) {
            if (t instanceof RequestBodyLimitFilter.BodyTooLargeException) {
                return error(CommonErrorCode.PAYLOAD_TOO_LARGE);
            }
        }
        return error(CommonErrorCode.INVALID_REQUEST);
    }

    /**
     * 나머지도 같은 모양으로. 스프링이 상태를 정해 둔 예외(없는 경로 404, 메서드 405 등)는 그 상태 그대로,
     * 그 밖은 500 INTERNAL_ERROR (내용은 로그에만).
     */
    @ExceptionHandler(Exception.class)
    public ResponseEntity<ErrorResponse> unexpected(Exception e) {
        // 사용자가 창을 닫아 응답을 못 씀: 서버 오류가 아니다 (쓸 곳도 없다)
        if (org.springframework.web.util.DisconnectedClientHelper.isClientDisconnectedException(e)) {
            log.debug("클라이언트 연결 끊김: {}", e.toString());
            return null;
        }
        if (e instanceof org.springframework.web.ErrorResponse known) {
            HttpStatus status = HttpStatus.valueOf(known.getStatusCode().value());
            // 공통 코드가 있는 상태는 그 코드로 (명세 공통 규칙). 스프링이 정한 5xx(비동기 시간 초과 등)도 로그를 남긴다
            if (status == HttpStatus.BAD_REQUEST) return error(CommonErrorCode.INVALID_REQUEST);
            if (status == HttpStatus.CONTENT_TOO_LARGE) return error(CommonErrorCode.PAYLOAD_TOO_LARGE);
            if (status.is5xxServerError()) {
                log.error("처리하지 못한 예외 ({})", status.value(), e);
                return error(CommonErrorCode.INTERNAL_ERROR);
            }
            return ResponseEntity.status(status).body(ErrorResponse.of(status.name()));
        }
        log.error("처리하지 못한 예외", e);
        return error(CommonErrorCode.INTERNAL_ERROR);
    }

    private static ResponseEntity<ErrorResponse> error(ErrorCode code) {
        return ResponseEntity.status(code.status()).body(ErrorResponse.of(code));
    }
}
