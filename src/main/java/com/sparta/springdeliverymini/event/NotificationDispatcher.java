package com.sparta.springdeliverymini.event;

import com.sparta.springdeliverymini.config.NotificationProperties;
import com.sparta.springdeliverymini.entity.Notification;
import com.sparta.springdeliverymini.repository.NotificationRepository;
import io.micrometer.core.instrument.MeterRegistry;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;

// 저장된 알림을 발송한다.
//
// - Consumer와 나눴기 때문에 발송이 느리거나 실패해도 Kafka 메시지 처리는 막히지 않는다.
// - SKIP LOCKED로 행을 잡아 서버가 여러 대여도 한 알림은 한 서버만 보낸다.
// - 보낸 뒤 결과를 기록하기 전에 서버가 죽으면 같은 알림이 한 번 더 갈 수 있다.
@Slf4j
@Component
public class NotificationDispatcher {

    private final NotificationRepository notificationRepository;
    private final NotificationSender sender;
    private final NotificationProperties properties;
    private final Clock clock;
    private final MeterRegistry meterRegistry;

    public NotificationDispatcher(NotificationRepository notificationRepository, NotificationSender sender,
                                  NotificationProperties properties, Clock clock, MeterRegistry meterRegistry) {
        this.notificationRepository = notificationRepository;
        this.sender = sender;
        this.properties = properties;
        this.clock = clock;
        this.meterRegistry = meterRegistry;
        // 0으로 먼저 등록해야 알림 규칙의 increase()가 첫 번째부터 잡는다
        for (String result : List.of("sent", "retry", "failed")) {
            meterRegistry.counter("notification.send", "result", result);
        }
    }

    @Transactional
    public DispatchResult dispatchPending() {
        NotificationProperties.Dispatcher dispatcher = properties.dispatcher();
        List<Notification> notifications = notificationRepository.findSendableForUpdate(
                LocalDateTime.now(clock), dispatcher.batchSize());

        int sent = 0;
        int retry = 0;
        int failed = 0;
        for (Notification notification : notifications) {
            try {
                sender.send(notification);
                notification.markSent(LocalDateTime.now(clock));
                sent++;
            } catch (RuntimeException e) {
                // 한 건이 실패해도 나머지는 계속 보낸다
                notification.recordSendFailure(summary(e), LocalDateTime.now(clock),
                        dispatcher.maxAttempts(), dispatcher.retryDelay());
                if (notification.isSendPending()) {
                    retry++;
                    log.warn("알림 발송 실패 — 재시도 예정 notificationId={}, attempt={}, nextSendAt={}, error={}",
                            notification.getId(), notification.getSendAttemptCount(),
                            notification.getNextSendAt(), notification.getLastSendError());
                } else {
                    failed++;
                    log.error("알림 발송 재시도 한도 초과 — FAILED notificationId={}, attempt={}, error={}",
                            notification.getId(), notification.getSendAttemptCount(), notification.getLastSendError());
                }
            }
        }
        count("sent", sent);
        count("retry", retry);
        count("failed", failed);
        return new DispatchResult(sent, retry, failed);
    }

    private void count(String result, int amount) {
        if (amount > 0) {
            meterRegistry.counter("notification.send", "result", result).increment(amount);
        }
    }

    private static String summary(Throwable e) {
        String message = e.getMessage();
        return message == null ? e.getClass().getName() : e.getClass().getName() + ": " + message;
    }

    // retry는 다시 시도할 건수, failed는 한도를 넘겨 끝낸 건수
    public record DispatchResult(int sent, int retry, int failed) {
    }
}
