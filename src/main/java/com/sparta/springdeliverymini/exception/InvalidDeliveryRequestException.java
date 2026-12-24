package com.sparta.springdeliverymini.exception;

// 배달 요청사항 형식 위반 (400)
public class InvalidDeliveryRequestException extends RuntimeException {

    public InvalidDeliveryRequestException(String message) {
        super(message);
    }
}
