package com.sparta.deliverybackoffice.error;

import org.egovframe.rte.fdl.cmmn.exception.EgovBizException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.ObjectError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.ServletWebRequest;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

import java.util.Map;

@RestControllerAdvice
public class GlobalExceptionHandler extends ResponseEntityExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    // eGovFrame의 업무 예외는 HTTP 상태를 모르므로 메시지 키로 정함. 여기 없는 키는 400
    private static final Map<String, HttpStatus> BIZ_STATUS = Map.of(
            "code.group.notFound", HttpStatus.NOT_FOUND,
            "code.notFound", HttpStatus.NOT_FOUND,
            "code.group.duplicate", HttpStatus.CONFLICT,
            "code.duplicate", HttpStatus.CONFLICT,
            "code.modified", HttpStatus.CONFLICT);

    @ExceptionHandler(EgovBizException.class)
    public ResponseEntity<Object> handleBiz(EgovBizException e, WebRequest request) {
        HttpStatus status = BIZ_STATUS.getOrDefault(e.getMessageKey(), HttpStatus.BAD_REQUEST);
        return respond(status, e.getMessage(), request);
    }

    // 내부 정보(SQL 등)가 섞일 수 있는 예외 메시지는 로그에만 남김
    @ExceptionHandler(Exception.class)
    public ResponseEntity<Object> handleUnexpected(Exception e, WebRequest request) {
        log.error("처리하지 못한 오류", e);
        return respond(HttpStatus.INTERNAL_SERVER_ERROR, "일시적인 오류가 발생했습니다. 잠시 후 다시 시도해주세요.", request);
    }

    // 스프링이 던지는 요청 오류(400·404·405·415 등)도 같은 형식으로
    @Override
    protected ResponseEntity<Object> handleExceptionInternal(Exception e, Object body, HttpHeaders headers,
                                                             HttpStatusCode statusCode, WebRequest request) {
        HttpStatus status = HttpStatus.valueOf(statusCode.value());
        if (status.is5xxServerError()) {
            log.error("처리하지 못한 오류", e);
        }
        return ResponseEntity.status(status).headers(headers)
                .body(ApiErrorResponse.of(status, null, message(e, status), path(request)));
    }

    private String message(Exception e, HttpStatus status) {
        if (e instanceof MethodArgumentNotValidException invalid) {
            return invalid.getBindingResult().getAllErrors().stream()
                    .map(ObjectError::getDefaultMessage)
                    .sorted() // 검증 순서가 매번 달라 같은 요청의 문구가 바뀌지 않도록
                    .findFirst().orElse("요청 값이 올바르지 않습니다.");
        }
        return switch (status) {
            case BAD_REQUEST -> "요청 형식이 올바르지 않습니다.";
            case NOT_FOUND -> "요청한 주소를 찾을 수 없습니다.";
            case METHOD_NOT_ALLOWED -> "지원하지 않는 요청 방식입니다.";
            default -> "요청을 처리할 수 없습니다.";
        };
    }

    private ResponseEntity<Object> respond(HttpStatus status, String message, WebRequest request) {
        return ResponseEntity.status(status).body(ApiErrorResponse.of(status, null, message, path(request)));
    }

    private String path(WebRequest request) {
        return ((ServletWebRequest) request).getRequest().getRequestURI();
    }
}
