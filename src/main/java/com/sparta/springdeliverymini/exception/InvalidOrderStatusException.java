package com.sparta.springdeliverymini.exception;

// 엔티티가 HTTP 상태를 알지 않도록 ApiException과 나눴다. GlobalExceptionHandler가 409로 바꾼다.
// code를 지정하지 않으면 INVALID_ORDER_STATUS
public class InvalidOrderStatusException extends RuntimeException {

    private final ErrorCode code;

    public InvalidOrderStatusException(String message) {
        this(ErrorCode.INVALID_ORDER_STATUS, message);
    }

    public InvalidOrderStatusException(ErrorCode code, String message) {
        super(message);
        this.code = code;
    }

    public ErrorCode getCode() {
        return code;
    }
}
