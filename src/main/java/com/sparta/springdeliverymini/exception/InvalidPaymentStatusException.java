package com.sparta.springdeliverymini.exception;

// 이미 환불된 결제를 다시 환불하는 경우 등 (409). code를 지정하지 않으면 INVALID_PAYMENT_STATUS
public class InvalidPaymentStatusException extends RuntimeException {

    private final ErrorCode code;

    public InvalidPaymentStatusException(String message) {
        this(ErrorCode.INVALID_PAYMENT_STATUS, message);
    }

    public InvalidPaymentStatusException(ErrorCode code, String message) {
        super(message);
        this.code = code;
    }

    public ErrorCode getCode() {
        return code;
    }
}
