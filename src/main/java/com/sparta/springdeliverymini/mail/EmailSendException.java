package com.sparta.springdeliverymini.mail;

// 로그에 남으므로 메시지에 API 키와 받는 주소를 넣지 않는다
public class EmailSendException extends RuntimeException {

    public EmailSendException(String message) {
        super(message);
    }
}
