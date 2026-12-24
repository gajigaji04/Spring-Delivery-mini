package com.sparta.springdeliverymini.event;

import com.sparta.springdeliverymini.entity.*;
import com.sparta.springdeliverymini.repository.OutboxEventRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.UUID;

// 업무 트랜잭션 안에서 이벤트를 저장한다.
// 이벤트만 따로 커밋되는 실수를 막으려고 MANDATORY를 쓴다. 트랜잭션 밖에서 부르면 예외가 난다
@Component
@RequiredArgsConstructor
public class OutboxEventRecorder {

    private final OutboxEventRepository outboxEventRepository;
    private final ObjectMapper objectMapper;
    private final Clock clock;

    @Transactional(propagation = Propagation.MANDATORY)
    public void paymentCompleted(Payment payment) {
        record(OutboxEventType.PAYMENT_COMPLETED, payment.getOrder(), payment.getId(), payment.getAmount(), null);
    }

    @Transactional(propagation = Propagation.MANDATORY)
    // 알림에는 이번에 환불한 금액이 들어간다
    public void paymentRefunded(PaymentRefund refund) {
        Payment payment = refund.getPayment();
        record(OutboxEventType.PAYMENT_REFUNDED, payment.getOrder(), payment.getId(), refund.getAmount(), null);
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void deliveryCompleted(Order order) {
        record(OutboxEventType.DELIVERY_COMPLETED, order, null, order.getTotalPrice(), null);
    }

    // 거절과 환불을 알림 하나로 알리므로 PAYMENT_REFUNDED는 따로 남기지 않는다
    @Transactional(propagation = Propagation.MANDATORY)
    public void orderRejected(Payment payment) {
        Order order = payment.getOrder();
        record(OutboxEventType.ORDER_REJECTED, order, payment.getId(), payment.getAmount(),
                order.getRejection().summary());
    }

    // 취소와 환불도 알림 하나로 알린다
    @Transactional(propagation = Propagation.MANDATORY)
    public void orderCancelled(Payment payment) {
        record(OutboxEventType.ORDER_CANCELLED, payment.getOrder(), payment.getId(), payment.getAmount(), null);
    }

    private void record(OutboxEventType type, Order order, Long paymentId, long amount, String reason) {
        LocalDateTime now = LocalDateTime.now(clock);
        UUID eventId = UUID.randomUUID();
        DeliveryEventMessage message = new DeliveryEventMessage(
                eventId,
                type,
                order.getId(),
                paymentId,
                order.getStore().getId(),
                order.getUser().getId(),
                order.getStore().getOwner().getId(),
                amount,
                now,
                reason
        );
        outboxEventRepository.save(
                OutboxEvent.pending(eventId, type, order.getId(), objectMapper.writeValueAsString(message), now));
    }
}
