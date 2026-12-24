package com.sparta.springdeliverymini.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.util.StringUtils;

import java.net.URI;
import java.time.Duration;

// notification.*
//
// sender: log(기본) 또는 slack. enum이라 오타가 있으면 기동하지 않는다.
@ConfigurationProperties(prefix = "notification")
public record NotificationProperties(Dispatcher dispatcher, Sender sender, Slack slack) {

    public enum Sender { LOG, SLACK }

    public NotificationProperties {
        if (dispatcher == null) {
            throw new IllegalArgumentException("notification.dispatcher 설정이 필요합니다.");
        }
        if (sender == null) {
            sender = Sender.LOG;
        }
        // URL이 없으면 모든 발송이 실패해 FAILED로 쌓이기만 하므로 기동할 때 막는다
        if (sender == Sender.SLACK) {
            if (slack == null) {
                throw new IllegalArgumentException("notification.sender=slack이면 notification.slack 설정이 필요합니다.");
            }
            slack.validate();
        }
    }

    // enabled가 false여도 알림 기록은 저장되고, 켜진 서버가 발송한다.
    // max-attempts번 실패하면 FAILED로 끝낸다. 늦은 알림은 가치가 떨어져 고정 간격으로 짧게만 재시도한다
    public record Dispatcher(boolean enabled, Duration fixedDelay, int batchSize, int maxAttempts,
                             Duration retryDelay) {

        public Dispatcher {
            requirePositive("dispatcher.fixed-delay", fixedDelay);
            requirePositive("dispatcher.retry-delay", retryDelay);
            if (batchSize < 1 || maxAttempts < 1) {
                throw new IllegalArgumentException("notification.dispatcher.batch-size, max-attempts는 1 이상이어야 합니다.");
            }
        }
    }

    // URL만 알면 누구나 보낼 수 있으므로 비밀 값으로 다룬다. 오류 메시지와 toString에 넣지 않는다.
    // 알림 행을 잠근 채 발송하므로 시간 제한이 없으면 Slack 장애 때 커넥션을 오래 잡는다
    public record Slack(String webhookUrl, Duration connectTimeout, Duration readTimeout) {

        void validate() {
            if (!StringUtils.hasText(webhookUrl)) {
                throw new IllegalArgumentException(
                        "notification.sender=slack이면 notification.slack.webhook-url(SLACK_WEBHOOK_URL)이 필요합니다.");
            }
            if (!isHttpUrl(webhookUrl)) {
                throw new IllegalArgumentException(
                        "notification.slack.webhook-url은 http(s) 절대 주소여야 합니다. (값은 보안상 출력하지 않음)");
            }
            requirePositive("slack.connect-timeout", connectTimeout);
            requirePositive("slack.read-timeout", readTimeout);
        }

        private static boolean isHttpUrl(String value) {
            try {
                URI uri = URI.create(value.trim());
                return uri.getHost() != null
                        && ("https".equalsIgnoreCase(uri.getScheme()) || "http".equalsIgnoreCase(uri.getScheme()));
            } catch (IllegalArgumentException e) {
                return false;
            }
        }

        // 로그에 찍혀도 URL이 남지 않게 한다
        @Override
        public String toString() {
            return "Slack[webhookUrl=" + (StringUtils.hasText(webhookUrl) ? "******" : "(없음)")
                    + ", connectTimeout=" + connectTimeout + ", readTimeout=" + readTimeout + "]";
        }
    }

    private static void requirePositive(String name, Duration value) {
        if (value == null || value.isNegative() || value.isZero()) {
            throw new IllegalArgumentException("notification." + name + "는 0보다 커야 합니다: " + value);
        }
    }
}
