package com.sparta.springdeliverymini.exception;

import com.sparta.springdeliverymini.logging.TraceIdFilter;
import org.slf4j.MDC;
import org.springframework.http.HttpStatus;

// 모든 오류 응답의 공통 형식. SecurityConfig의 401·403도 같은 형식을 쓴다.
// { "status": 401, "error": "Unauthorized", "code": "TOKEN_EXPIRED", "message": "...", "path": "/api/...", "traceId": "..." }
//
// 화면이 message 문구로 분기하지 않도록, 대응이 달라지는 오류에는 code를 준다. 나머지는 null이다.
// traceId는 응답 헤더와 서버 로그에도 남아, 문의받은 값으로 로그를 찾을 수 있다.
public record ApiErrorResponse(int status, String error, String code, String message, String path, String traceId) {

    public static ApiErrorResponse of(HttpStatus status, String message, String path) {
        return of(status, null, message, path);
    }

    public static ApiErrorResponse of(HttpStatus status, ErrorCode code, String message, String path) {
        return new ApiErrorResponse(status.value(), status.getReasonPhrase(), code == null ? null : code.name(),
                message, path, MDC.get(TraceIdFilter.MDC_KEY));
    }
}
