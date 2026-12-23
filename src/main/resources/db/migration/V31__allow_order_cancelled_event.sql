-- 고객의 결제완료 주문 취소를 사장님에게 알리는 이벤트 (entity.OutboxEventType과 같은 목록)
--   기존 행은 바꾸지 않음: 이벤트 종류 CHECK에 값 하나만 추가
ALTER TABLE outbox_events DROP CONSTRAINT outbox_events_event_type_check;
ALTER TABLE outbox_events ADD CONSTRAINT outbox_events_event_type_check CHECK (
    event_type IN ('PAYMENT_COMPLETED', 'PAYMENT_REFUNDED', 'DELIVERY_COMPLETED', 'ORDER_REJECTED', 'ORDER_CANCELLED'));
