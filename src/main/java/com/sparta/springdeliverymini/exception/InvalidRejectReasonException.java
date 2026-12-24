package com.sparta.springdeliverymini.exception;

// 고를 수 없는 사유, 기타인데 설명 없음, 설명 형식 위반 (400)
public class InvalidRejectReasonException extends RuntimeException {

    public InvalidRejectReasonException(String message) {
        super(message);
    }
}
