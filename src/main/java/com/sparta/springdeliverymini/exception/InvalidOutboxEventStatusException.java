package com.sparta.springdeliverymini.exception;

// FAILED가 아닌 이벤트를 재발행하는 경우 등 (409)
public class InvalidOutboxEventStatusException extends RuntimeException {

    public InvalidOutboxEventStatusException(String message) {
        super(message);
    }
}
