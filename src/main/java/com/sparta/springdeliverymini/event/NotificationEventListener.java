package com.sparta.springdeliverymini.event;

import com.sparta.springdeliverymini.service.NotificationService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;

// 이벤트를 받아 알림으로 저장한다. 형식 오류는 바로 DLT로 가고, DB 장애 같은 예외는 그대로 던져 재시도하게 한다
@Slf4j
@Component
@RequiredArgsConstructor
public class NotificationEventListener {

    private final ObjectMapper objectMapper;
    private final NotificationService notificationService;

    @KafkaListener(id = "notification-listener", groupId = "notification", topics = "${outbox.topic}")
    public void onMessage(ConsumerRecord<String, String> record) {
        DeliveryEventMessage message = parse(objectMapper, record.value());
        boolean saved = notificationService.handle(message);
        log.info("이벤트 수신 eventId={}, type={}, orderId={}, partition={}, offset={}, result={}",
                message.eventId(), message.eventType(), message.orderId(), record.partition(), record.offset(),
                saved ? "알림 저장" : "중복 무시");
    }

    // DirectOutboxSender도 함께 쓴다
    static DeliveryEventMessage parse(ObjectMapper objectMapper, String value) {
        if (value == null || value.isBlank()) {
            throw new InvalidEventMessageException("본문이 없는 메시지입니다.");
        }
        DeliveryEventMessage message;
        try {
            message = objectMapper.readValue(value, DeliveryEventMessage.class);
        } catch (JacksonException e) {
            throw new InvalidEventMessageException("이벤트 JSON을 해석할 수 없습니다: " + e.getOriginalMessage(), e);
        }
        if (message == null) {
            throw new InvalidEventMessageException("본문이 없는 메시지입니다.");
        }
        message.validate();
        return message;
    }
}
