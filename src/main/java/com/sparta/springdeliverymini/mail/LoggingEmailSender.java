package com.sparta.springdeliverymini.mail;

import lombok.extern.slf4j.Slf4j;

// 메일을 보내지 않고 본문을 로그로 남긴다. 재설정 링크가 그대로 남으므로 운영에서는 쓸 수 없다
@Slf4j
public class LoggingEmailSender implements EmailSender {

    @Override
    public void send(EmailMessage message) {
        log.info("[메일 발송(log)] to={}, subject={}\n{}", message.to(), message.subject(), message.text());
    }
}
