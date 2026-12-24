package com.sparta.springdeliverymini.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.util.StringUtils;

import java.time.Duration;

// mail.*
//
// sender: none(발송 안 함), log(로컬과 테스트), brevo. enum이라 오타가 있으면 기동하지 않는다.
// from-address: Brevo에서 인증한 주소여야 한다.
@ConfigurationProperties(prefix = "mail")
public record MailProperties(Sender sender, String fromAddress, String fromName, Brevo brevo) {

    public enum Sender { NONE, LOG, BREVO }

    public MailProperties {
        if (sender == null) {
            sender = Sender.NONE;
        }
        if (!StringUtils.hasText(fromName)) {
            fromName = "Spring Delivery";
        }
        // 키나 발신 주소가 없으면 모든 발송이 실패하므로 기동할 때 막는다. 값은 메시지에 넣지 않는다
        if (sender == Sender.BREVO) {
            if (brevo == null || !StringUtils.hasText(brevo.apiKey()) || !StringUtils.hasText(brevo.apiUrl())) {
                throw new IllegalArgumentException("mail.sender=brevo이면 mail.brevo.api-key(BREVO_API_KEY)가 필요합니다.");
            }
            if (!StringUtils.hasText(fromAddress)) {
                throw new IllegalArgumentException("mail.sender=brevo이면 mail.from-address(MAIL_FROM_ADDRESS)가 필요합니다.");
            }
            brevo.validate();
        }
    }

    // none이면 링크를 전달할 방법이 없어 비밀번호 찾기를 503으로 거절한다
    public boolean enabled() {
        return sender != Sender.NONE;
    }

    // 시간 제한이 없으면 메일 전용 스레드의 큐가 막힌다. toString에는 키를 넣지 않는다
    public record Brevo(String apiKey, String apiUrl, Duration connectTimeout, Duration readTimeout) {

        void validate() {
            if (connectTimeout == null || readTimeout == null || connectTimeout.isNegative() || connectTimeout.isZero()
                    || readTimeout.isNegative() || readTimeout.isZero()) {
                throw new IllegalArgumentException("mail.brevo.connect-timeout, read-timeout은 0보다 커야 합니다.");
            }
        }

        @Override
        public String toString() {
            return "Brevo[apiUrl=" + apiUrl + ", connectTimeout=" + connectTimeout + ", readTimeout=" + readTimeout + "]";
        }
    }
}
