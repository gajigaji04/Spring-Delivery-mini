package com.sparta.springdeliverymini.config;

import com.sparta.springdeliverymini.mail.BrevoEmailSender;
import com.sparta.springdeliverymini.mail.EmailSendException;
import com.sparta.springdeliverymini.mail.EmailSender;
import com.sparta.springdeliverymini.mail.LoggingEmailSender;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import tools.jackson.databind.ObjectMapper;

@Configuration
public class MailConfig {

    // 테스트가 가짜 발송기를 등록했으면 만들지 않는다.
    // none이면 PasswordResetService가 먼저 503으로 응답하므로 실제로 불리지 않는다
    @Bean
    @ConditionalOnMissingBean(EmailSender.class)
    EmailSender emailSender(MailProperties properties, ObjectMapper objectMapper) {
        return switch (properties.sender()) {
            case NONE -> message -> {
                throw new EmailSendException("메일 발송이 꺼져 있습니다 (mail.sender=none)");
            };
            case LOG -> new LoggingEmailSender();
            case BREVO -> BrevoEmailSender.create(properties, objectMapper);
        };
    }
}
