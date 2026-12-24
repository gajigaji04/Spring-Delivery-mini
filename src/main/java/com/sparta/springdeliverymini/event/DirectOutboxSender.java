package com.sparta.springdeliverymini.event;

import com.sparta.springdeliverymini.entity.OutboxEvent;
import com.sparta.springdeliverymini.service.NotificationService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.ObjectMapper;

import java.util.concurrent.CompletableFuture;

// Kafka를 띄울 수 없는 무료 배포에서 알림 처리를 직접 호출한다.
//
// - OutboxPublisher의 트랜잭션에 합류하면 알림 처리가 실패할 때 실패 기록까지 롤백되므로 REQUIRES_NEW로 나눈다.
// - 알림을 저장한 뒤 발행 결과 기록이 실패하면 다시 전달된다. 중복은 Kafka를 쓸 때처럼 eventId로 거른다.
// - DLT가 없는 대신 재시도 한도를 넘으면 FAILED로 남아 관리자가 재발행한다.
@Slf4j
@Component
@ConditionalOnProperty(name = "outbox.delivery", havingValue = "direct")
public class DirectOutboxSender implements OutboxSender {

    private final ObjectMapper objectMapper;
    private final NotificationService notificationService;
    private final TransactionTemplate requiresNew;

    public DirectOutboxSender(ObjectMapper objectMapper, NotificationService notificationService,
                              PlatformTransactionManager transactionManager) {
        this.objectMapper = objectMapper;
        this.notificationService = notificationService;
        this.requiresNew = new TransactionTemplate(transactionManager);
        this.requiresNew.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    @Override
    public CompletableFuture<?> send(OutboxEvent event) {
        try {
            DeliveryEventMessage message = NotificationEventListener.parse(objectMapper, event.getPayload());
            Boolean saved = requiresNew.execute(status -> notificationService.handle(message));
            log.info("이벤트 직접 전달 eventId={}, type={}, orderId={}, result={}",
                    message.eventId(), message.eventType(), message.orderId(),
                    Boolean.TRUE.equals(saved) ? "알림 저장" : "중복 무시");
            return CompletableFuture.completedFuture(saved);
        } catch (RuntimeException e) {
            return CompletableFuture.failedFuture(e);
        }
    }
}
