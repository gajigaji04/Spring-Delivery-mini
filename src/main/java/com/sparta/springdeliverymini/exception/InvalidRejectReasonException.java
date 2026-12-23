package com.sparta.springdeliverymini.exception;

// 주문 거절 사유 위반 (없거나 숨긴 사유, 기타인데 설명 없음, 설명 형식)
// 400 + code INVALID_REJECT_REASON 변환은 GlobalExceptionHandler에서 처리 (InvalidDeliveryRequestException과 같은 방식)
public class InvalidRejectReasonException extends RuntimeException {

    public InvalidRejectReasonException(String message) {
        super(message);
    }
}
