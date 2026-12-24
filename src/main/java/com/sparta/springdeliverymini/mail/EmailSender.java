package com.sparta.springdeliverymini.mail;

// 실패하면 EmailSendException을 던진다. 응답은 이미 나갔으므로 PasswordResetMailer가 로그만 남긴다
public interface EmailSender {

    void send(EmailMessage message);
}
