package com.sparta.springdeliverymini.event;

import com.sparta.springdeliverymini.config.NotificationProperties;
import com.sparta.springdeliverymini.entity.Notification;
import com.sparta.springdeliverymini.entity.OutboxEventType;
import lombok.extern.slf4j.Slf4j;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpConnectTimeoutException;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Map;

// 운영 채널 한 곳으로 보내는 Slack 발송기.
//
// - 채널 참가자 모두가 보므로 주문 번호와 금액은 넣지 않는다. 자세한 내용은 notification id로 DB에서 찾는다.
// - 예외 메시지는 DB와 로그에 남으므로 웹훅 URL을 넣지 않는다. 원인 예외에도 주소가 있을 수 있어 붙이지 않는다.
// - 429도 다른 실패와 같이 재시도한다. 재시도 간격이 1분이라 Retry-After는 따로 보지 않는다.
@Slf4j
public class SlackNotificationSender implements NotificationSender {

    // Slack은 오류 본문으로 짧은 문자열을 준다
    private static final int MAX_ERROR_BODY_LENGTH = 200;

    private final HttpClient httpClient;
    private final URI webhookUri;
    private final Duration readTimeout;
    private final ObjectMapper objectMapper;

    SlackNotificationSender(HttpClient httpClient, URI webhookUri, Duration readTimeout, ObjectMapper objectMapper) {
        this.httpClient = httpClient;
        this.webhookUri = webhookUri;
        this.readTimeout = readTimeout;
        this.objectMapper = objectMapper;
    }

    public static SlackNotificationSender create(NotificationProperties.Slack slack, ObjectMapper objectMapper) {
        HttpClient httpClient = HttpClient.newBuilder()
                .connectTimeout(slack.connectTimeout())
                // 요청 본문이 다른 곳으로 가지 않게 한다
                .followRedirects(HttpClient.Redirect.NEVER)
                .build();
        log.info("알림 발송기: Slack Incoming Webhook (connectTimeout={}, readTimeout={})",
                slack.connectTimeout(), slack.readTimeout());
        return new SlackNotificationSender(httpClient, URI.create(slack.webhookUrl().trim()), slack.readTimeout(),
                objectMapper);
    }

    @Override
    public void send(Notification notification) {
        HttpRequest request = HttpRequest.newBuilder(webhookUri)
                // 응답 헤더를 받기까지의 상한
                .timeout(readTimeout)
                .header("Content-Type", "application/json; charset=utf-8")
                .POST(HttpRequest.BodyPublishers.ofString(body(notification), StandardCharsets.UTF_8))
                .build();

        HttpResponse<String> response;
        try {
            response = httpClient.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        } catch (HttpConnectTimeoutException e) {
            throw new SlackSendException("Slack 연결 시간 초과");
        } catch (HttpTimeoutException e) {
            throw new SlackSendException("Slack 응답 시간 초과");
        } catch (IOException e) {
            // 예외 종류만 남긴다
            throw new SlackSendException("Slack 요청 실패 (" + e.getClass().getSimpleName() + ")");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new SlackSendException("Slack 발송 중 인터럽트");
        }

        int status = response.statusCode();
        if (status == 429) {
            throw new SlackSendException("Slack 요청 한도 초과 status=429, retryAfter="
                    + response.headers().firstValue("Retry-After").orElse("-"));
        }
        if (status < 200 || status >= 300) {
            throw new SlackSendException("Slack 비정상 응답 status=" + status + ", body=" + abbreviate(response.body()));
        }
        log.debug("Slack 알림 발송 notificationId={}", notification.getId());
    }

    String body(Notification notification) {
        return objectMapper.writeValueAsString(Map.of("text", text(notification)));
    }

    static String text(Notification notification) {
        return "[배달 알림] " + label(notification.getEventType())
                + " 알림이 생성되었습니다. (notificationId=" + notification.getId() + ")";
    }

    // default를 두지 않아 새 이벤트 종류가 생기면 컴파일 오류로 알 수 있다
    private static String label(OutboxEventType type) {
        return switch (type) {
            case PAYMENT_COMPLETED -> "결제 완료";
            case PAYMENT_REFUNDED -> "환불 완료";
            case DELIVERY_COMPLETED -> "배달 완료";
            case ORDER_REJECTED -> "주문 거절";
            case ORDER_CANCELLED -> "주문 취소";
        };
    }

    private static String abbreviate(String body) {
        if (body == null || body.isBlank()) {
            return "(없음)";
        }
        String oneLine = body.strip().replaceAll("\\s+", " ");
        return oneLine.length() <= MAX_ERROR_BODY_LENGTH ? oneLine : oneLine.substring(0, MAX_ERROR_BODY_LENGTH) + "...";
    }

    // 메시지가 DB에 저장되므로 웹훅 URL을 넣지 않는다
    public static class SlackSendException extends RuntimeException {
        public SlackSendException(String message) {
            super(message);
        }
    }
}
