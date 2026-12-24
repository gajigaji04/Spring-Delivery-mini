package com.sparta.springdeliverymini.config;

import com.sparta.springdeliverymini.event.InvalidEventMessageException;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.apache.kafka.clients.admin.NewTopic;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.TopicPartition;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.config.TopicBuilder;
import org.springframework.kafka.core.KafkaOperations;
import org.springframework.kafka.listener.CommonErrorHandler;
import org.springframework.kafka.listener.DeadLetterPublishingRecoverer;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.util.backoff.FixedBackOff;

@Configuration
public class KafkaConfig {

    // 메시지 키가 주문 id라 같은 주문의 이벤트는 한 파티션에 순서대로 쌓인다. 단일 브로커라 복제는 1
    static final int PARTITIONS = 3;

    // Kafka에 접속하지 못해도 기동은 계속된다
    @Bean
    NewTopic deliveryEventsTopic(OutboxProperties properties) {
        return TopicBuilder.name(properties.topic()).partitions(PARTITIONS).replicas(1).build();
    }

    // DeadLetterPublishingRecoverer가 원래 파티션 번호 그대로 보내므로 파티션 수를 같게 둔다
    @Bean
    NewTopic deliveryEventsDeadLetterTopic(OutboxProperties properties) {
        return TopicBuilder.name(properties.deadLetterTopic()).partitions(PARTITIONS).replicas(1).build();
    }

    // 재시도해도 실패하면 DLT로 보내고 다음 메시지를 처리한다. 형식이 잘못된 메시지는 재시도해도 같으므로 바로 보낸다.
    // DLT 전송까지 실패하면 오프셋을 넘기지 않아 메시지를 잃지 않는다
    @Bean
    CommonErrorHandler kafkaErrorHandler(KafkaOperations<?, ?> kafkaOperations, OutboxProperties properties,
                                         MeterRegistry meterRegistry) {
        OutboxProperties.Consumer consumer = properties.consumer();
        DefaultErrorHandler handler = new DefaultErrorHandler(deadLetterRecoverer(kafkaOperations, properties, meterRegistry),
                new FixedBackOff(consumer.retryInterval().toMillis(), consumer.retryAttempts()));
        handler.addNotRetryableExceptions(InvalidEventMessageException.class);
        return handler;
    }

    // 적재 수는 전송이 성공한 뒤에 센다. 토픽을 정할 때 세면 전송이 실패해 재시도할 때마다 다시 세게 된다
    static DeadLetterPublishingRecoverer deadLetterRecoverer(KafkaOperations<?, ?> kafkaOperations,
                                                             OutboxProperties properties, MeterRegistry meterRegistry) {
        // 0으로 먼저 등록해야 알림 규칙이 첫 번째부터 잡는다
        Counter deadLetters = meterRegistry.counter("outbox.dlt.records");
        return new DeadLetterPublishingRecoverer(kafkaOperations,
                (record, exception) -> new TopicPartition(properties.deadLetterTopic(), record.partition())) {
            @Override
            protected void publish(ProducerRecord<Object, Object> outRecord, KafkaOperations<Object, Object> kafkaTemplate,
                                   ConsumerRecord<?, ?> inRecord) {
                super.publish(outRecord, kafkaTemplate, inRecord);
                deadLetters.increment();
            }
        };
    }
}
