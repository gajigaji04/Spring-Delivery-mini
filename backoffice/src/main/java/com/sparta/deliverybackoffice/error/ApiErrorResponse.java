package com.sparta.deliverybackoffice.error;

import org.springframework.http.HttpStatus;

// 기존 앱의 ApiErrorResponse와 같은 필드 — 프론트가 두 앱의 오류를 한 가지 방식으로 처리
// traceId는 이 모듈에 추적 필터가 생기기 전까지 null
public record ApiErrorResponse(int status, String error, String code, String message, String path, String traceId) {

    public static ApiErrorResponse of(HttpStatus status, String code, String message, String path) {
        return new ApiErrorResponse(status.value(), status.getReasonPhrase(), code, message, path, null);
    }
}
