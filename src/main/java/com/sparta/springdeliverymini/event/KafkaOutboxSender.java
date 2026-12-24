package com.sparta.springdeliverymini.event;

import com.sparta.springdeliverymini.config.OutboxProperties;
import com.sparta.springdeliverymini.entity.OutboxEvent;
import lombok.RequiredArgsConstructor;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.util.concurrent.CompletableFuture;

@Component
@RequiredArgsConstructor
@ConditionalOnProperty(name = "outbox.delivery", havingValue = "kafka", matchIfMissing = true)
public class KafkaOutboxSender implements OutboxSender {

    private final KafkaTemplate<String, String> kafkaTemplate;
    private final OutboxProperties properties;

    // send가 바로 예외를 던져도 실패한 결과로 바꿔 다른 이벤트를 계속 처리하게 한다
    @Override
    public CompletableFuture<?> send(OutboxEvent event) {
        ProducerRecord<String, String> record = new ProducerRecord<>(
                properties.topic(), String.valueOf(event.getAggregateId()), event.getPayload());
        record.headers()
                .add(OutboxPublisher.HEADER_EVENT_ID, event.getEventId().toString().getBytes(StandardCharsets.UTF_8))
                .add(OutboxPublisher.HEADER_EVENT_TYPE, event.getEventType().name().getBytes(StandardCharsets.UTF_8));
        try {
            return kafkaTemplate.send(record);
        } catch (RuntimeException e) {
            return CompletableFuture.failedFuture(e);
        }
    }
}
