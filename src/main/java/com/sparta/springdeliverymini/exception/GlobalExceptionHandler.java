package com.sparta.springdeliverymini.exception;

import jakarta.servlet.http.HttpServletRequest;
import lombok.extern.slf4j.Slf4j;
import org.hibernate.exception.ConstraintViolationException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.transaction.CannotCreateTransactionException;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.ErrorResponse;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.async.AsyncRequestNotUsableException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

// 모든 예외를 ApiErrorResponse로 바꾼다.
// 4xx는 스택 트레이스 없이 WARN 한 줄, 5xx는 ERROR로 남기고 응답에는 내부 메시지를 넣지 않는다.
// 비밀번호가 섞일 수 있어 요청 본문과 파라미터 값은 로그에 남기지 않는다.
@Slf4j
@RestControllerAdvice
public class GlobalExceptionHandler {

    @ExceptionHandler(ApiException.class)
    public ResponseEntity<ApiErrorResponse> handleApiException(ApiException e, HttpServletRequest request) {
        log.warn("요청 실패 status={} code={} message={}", e.getStatus().value(), e.getCode(), e.getMessage());
        return jsonError(e.getStatus())
                .body(ApiErrorResponse.of(e.getStatus(), e.getCode(), e.getMessage(), request.getRequestURI()));
    }

    @ExceptionHandler(InvalidOrderStatusException.class)
    public ResponseEntity<ApiErrorResponse> handleInvalidOrderStatus(InvalidOrderStatusException e,
                                                                     HttpServletRequest request) {
        return clientError(HttpStatus.CONFLICT, e.getCode(), e.getMessage(), request);
    }

    @ExceptionHandler(InvalidDeliveryRequestException.class)
    public ResponseEntity<ApiErrorResponse> handleInvalidDeliveryRequest(InvalidDeliveryRequestException e,
                                                                         HttpServletRequest request) {
        return clientError(HttpStatus.BAD_REQUEST, ErrorCode.INVALID_DELIVERY_REQUEST, e.getMessage(), request);
    }

    @ExceptionHandler(InvalidRejectReasonException.class)
    public ResponseEntity<ApiErrorResponse> handleInvalidRejectReason(InvalidRejectReasonException e,
                                                                       HttpServletRequest request) {
        return clientError(HttpStatus.BAD_REQUEST, ErrorCode.INVALID_REJECT_REASON, e.getMessage(), request);
    }

    @ExceptionHandler(InvalidAddressException.class)
    public ResponseEntity<ApiErrorResponse> handleInvalidAddress(InvalidAddressException e,
                                                                 HttpServletRequest request) {
        return clientError(HttpStatus.BAD_REQUEST, ErrorCode.INVALID_ADDRESS, e.getMessage(), request);
    }

    @ExceptionHandler(InvalidSettlementStatusException.class)
    public ResponseEntity<ApiErrorResponse> handleInvalidSettlementStatus(InvalidSettlementStatusException e,
                                                                          HttpServletRequest request) {
        return clientError(HttpStatus.CONFLICT, e.getMessage(), request);
    }

    @ExceptionHandler(InvalidPaymentStatusException.class)
    public ResponseEntity<ApiErrorResponse> handleInvalidPaymentStatus(InvalidPaymentStatusException e,
                                                                       HttpServletRequest request) {
        return clientError(HttpStatus.CONFLICT, e.getCode(), e.getMessage(), request);
    }

    @ExceptionHandler(InvalidOutboxEventStatusException.class)
    public ResponseEntity<ApiErrorResponse> handleInvalidOutboxEventStatus(InvalidOutboxEventStatusException e,
                                                                           HttpServletRequest request) {
        return clientError(HttpStatus.CONFLICT, e.getMessage(), request);
    }

    @ExceptionHandler(InvalidMismatchStatusException.class)
    public ResponseEntity<ApiErrorResponse> handleInvalidMismatchStatus(InvalidMismatchStatusException e,
                                                                           HttpServletRequest request) {
        return clientError(HttpStatus.CONFLICT, e.getMessage(), request);
    }

    @ExceptionHandler(InvalidOwnerApplicationStatusException.class)
    public ResponseEntity<ApiErrorResponse> handleInvalidOwnerApplicationStatus(
            InvalidOwnerApplicationStatusException e, HttpServletRequest request) {
        return clientError(HttpStatus.CONFLICT, e.getMessage(), request);
    }

    // Service에서 처리하지 못한 DB 제약 위반. 어느 API에서든 날 수 있어 메시지를 특정하지 않는다.
    // DB 오류 상세에는 입력값이 들어 있으므로 로그에는 제약 조건 이름만 남긴다
    @ExceptionHandler(DataIntegrityViolationException.class)
    public ResponseEntity<ApiErrorResponse> handleDataIntegrity(DataIntegrityViolationException e,
                                                                HttpServletRequest request) {
        String constraint = (e.getCause() instanceof ConstraintViolationException cve)
                ? cve.getConstraintName() : "unknown";
        log.error("DB 제약 조건 위반 constraint={}", constraint);
        return jsonError(HttpStatus.CONFLICT)
                .body(ApiErrorResponse.of(HttpStatus.CONFLICT, "데이터 저장 중 제약 조건을 위반했습니다.",
                        request.getRequestURI()));
    }

    // 행 잠금 대기, 쿼리 실행, 커넥션 대기가 제한 시간을 넘긴 경우.
    // 요청은 반영되지 않았고 다시 시도하면 되므로 500이 아니라 503으로 응답한다
    @ExceptionHandler({PessimisticLockingFailureException.class, QueryTimeoutException.class,
            CannotCreateTransactionException.class})
    public ResponseEntity<ApiErrorResponse> handleDatabaseBusy(Exception e, HttpServletRequest request) {
        log.error("DB 응답 지연·사용 불가 {} {} cause={}", request.getMethod(), request.getRequestURI(),
                e.getClass().getSimpleName());
        return jsonError(HttpStatus.SERVICE_UNAVAILABLE)
                .body(ApiErrorResponse.of(HttpStatus.SERVICE_UNAVAILABLE,
                        "일시적으로 요청을 처리할 수 없습니다. 잠시 후 다시 시도해 주세요.", request.getRequestURI()));
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ApiErrorResponse> handleValidation(MethodArgumentNotValidException e,
                                                             HttpServletRequest request) {
        // 거부된 값에 비밀번호가 있을 수 있어 필드명과 검증 메시지만 쓴다
        String message = e.getBindingResult().getFieldErrors().stream()
                .map(error -> error.getField() + ": " + error.getDefaultMessage())
                .findFirst()
                .orElse("잘못된 요청입니다.");
        return clientError(HttpStatus.BAD_REQUEST, message, request);
    }

    @ExceptionHandler(MissingServletRequestParameterException.class)
    public ResponseEntity<ApiErrorResponse> handleMissingParameter(MissingServletRequestParameterException e,
                                                                   HttpServletRequest request) {
        return clientError(HttpStatus.BAD_REQUEST, e.getParameterName() + ": 필수 값입니다.", request);
    }

    // 날짜 자리에 "2026-13-01"이 오는 경우 등
    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ResponseEntity<ApiErrorResponse> handleTypeMismatch(MethodArgumentTypeMismatchException e,
                                                               HttpServletRequest request) {
        return clientError(HttpStatus.BAD_REQUEST, e.getName() + ": 형식이 올바르지 않습니다.", request);
    }

    // JSON 문법 오류나 enum에 없는 값. 여러 API에서 나므로 특정 필드를 언급하지 않는다
    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<ApiErrorResponse> handleNotReadable(HttpMessageNotReadableException e,
                                                              HttpServletRequest request) {
        return clientError(HttpStatus.BAD_REQUEST,
                "요청 본문 형식이 올바르지 않습니다. 값의 형식과 허용된 값을 확인해주세요.", request);
    }

    // 클라이언트가 이미 끊은 SSE 응답이라 쓸 곳이 없다. 아래 처리기로 가면 500 로그가 쌓이고 예외가 한 번 더 난다
    @ExceptionHandler(AsyncRequestNotUsableException.class)
    public void handleAsyncRequestNotUsable(AsyncRequestNotUsableException e) {
        log.debug("이미 끊긴 비동기 응답 message={}", e.getMessage());
    }

    // 404나 405 같은 Spring MVC 예외는 상태 코드를 유지하고 형식만 맞춘다. 나머지는 500
    @ExceptionHandler(Exception.class)
    public ResponseEntity<ApiErrorResponse> handleUnexpected(Exception e, HttpServletRequest request) {
        if (e instanceof ErrorResponse errorResponse) {
            HttpStatus status = HttpStatus.resolve(errorResponse.getStatusCode().value());
            if (status != null && status.is4xxClientError()) {
                String message = frameworkMessage(status);
                log.warn("요청 실패 status={} message={}", status.value(), message);
                // 405의 Allow 헤더 등을 그대로 전달한다
                return jsonError(status).headers(errorResponse.getHeaders())
                        .body(ApiErrorResponse.of(status, message, request.getRequestURI()));
            }
        }
        log.error("처리되지 않은 예외 {} {}", request.getMethod(), request.getRequestURI(), e);
        return jsonError(HttpStatus.INTERNAL_SERVER_ERROR)
                .body(ApiErrorResponse.of(HttpStatus.INTERNAL_SERVER_ERROR,
                        "서버 내부 오류가 발생했습니다. 문제가 계속되면 traceId와 함께 문의해주세요.",
                        request.getRequestURI()));
    }

    private ResponseEntity<ApiErrorResponse> clientError(HttpStatus status, String message,
                                                         HttpServletRequest request) {
        return clientError(status, null, message, request);
    }

    private ResponseEntity<ApiErrorResponse> clientError(HttpStatus status, ErrorCode code, String message,
                                                         HttpServletRequest request) {
        log.warn("요청 실패 status={} code={} message={}", status.value(), code, message);
        return jsonError(status)
                .body(ApiErrorResponse.of(status, code, message, request.getRequestURI()));
    }

    private String frameworkMessage(HttpStatus status) {
        return switch (status) {
            case NOT_FOUND -> "요청한 경로를 찾을 수 없습니다.";
            case METHOD_NOT_ALLOWED -> "지원하지 않는 HTTP 메서드입니다.";
            case UNSUPPORTED_MEDIA_TYPE -> "지원하지 않는 Content-Type입니다.";
            default -> "요청을 처리할 수 없습니다.";
        };
    }

    // SSE 구독처럼 Accept가 text/event-stream뿐이면 응답 형식을 정하지 못해 403이 500으로 바뀐다. 그래서 JSON으로 고정한다
    private static ResponseEntity.BodyBuilder jsonError(HttpStatusCode status) {
        return ResponseEntity.status(status).contentType(MediaType.APPLICATION_JSON);
    }
}
