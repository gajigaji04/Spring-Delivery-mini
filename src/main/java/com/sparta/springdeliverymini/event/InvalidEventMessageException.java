package com.sparta.springdeliverymini.event;

// JSON 오류, 필수 값 누락, 모르는 이벤트 종류. 재시도해도 같으므로 바로 DLT로 보낸다
public class InvalidEventMessageException extends RuntimeException {

    public InvalidEventMessageException(String message) {
        super(message);
    }

    public InvalidEventMessageException(String message, Throwable cause) {
        super(message, cause);
    }
}
