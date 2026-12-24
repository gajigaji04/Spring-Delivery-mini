package com.sparta.deliverybackoffice.error;

import org.springframework.http.HttpStatus;

// 프론트가 두 앱의 오류를 같은 방식으로 처리하도록 기존 앱과 필드를 맞췄다. 추적 필터가 없어 traceId는 null이다
public record ApiErrorResponse(int status, String error, String code, String message, String path, String traceId) {

    public static ApiErrorResponse of(HttpStatus status, String code, String message, String path) {
        return new ApiErrorResponse(status.value(), status.getReasonPhrase(), code, message, path, null);
    }
}
