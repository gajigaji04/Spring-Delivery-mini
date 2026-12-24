package com.sparta.springdeliverymini.exception;

// 이미 해결됐거나 닫힌 대사 불일치를 다시 처리하려 할 때 (→ 409, V34)
public class InvalidMismatchStatusException extends RuntimeException {

    public InvalidMismatchStatusException(String message) {
        super(message);
    }
}
