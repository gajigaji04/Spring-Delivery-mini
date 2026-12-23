-- 사장님 주문 거절 + 자동 환불
--   기존 행은 바꾸지 않음: orders에 NULL 허용 컬럼만 추가(기존 주문은 거절 기록 없음), 이벤트 종류 CHECK에 값 하나 추가
--
-- 거절은 새 주문 상태가 아니라 ORDER_CANCELLED + 거절 기록으로 저장
--   → 취소된 주문을 거르는 기존 조회(정산·통계·화면)가 그대로 맞고, 거절 여부는 rejected_at으로 구분
-- reject_code   : common_codes(ORDER_REJECT_REASON)의 코드 (V26)
-- reject_reason : 거절 당시의 사유 이름 — 관리자가 나중에 이름을 바꾸거나 숨겨도 고객이 본 사유는 그대로 남아야 함
-- reject_detail : 사장님이 덧붙인 설명 (선택, 기타 사유면 애플리케이션이 필수로 받음)
ALTER TABLE orders
    ADD COLUMN reject_code   varchar(50),
    ADD COLUMN reject_reason varchar(100),
    ADD COLUMN reject_detail varchar(100),
    ADD COLUMN rejected_at   timestamp(6);

-- 거절 기록은 코드·사유·시각이 함께 있거나 함께 없음, 있으면 취소된 주문
ALTER TABLE orders ADD CONSTRAINT orders_rejection_check CHECK (
    (rejected_at IS NULL AND reject_code IS NULL AND reject_reason IS NULL AND reject_detail IS NULL)
    OR (rejected_at IS NOT NULL AND reject_code IS NOT NULL AND reject_reason IS NOT NULL
        AND status = 'ORDER_CANCELLED'));

-- 고객에게 거절을 알리는 이벤트 (entity.OutboxEventType과 같은 목록)
ALTER TABLE outbox_events DROP CONSTRAINT outbox_events_event_type_check;
ALTER TABLE outbox_events ADD CONSTRAINT outbox_events_event_type_check CHECK (
    event_type IN ('PAYMENT_COMPLETED', 'PAYMENT_REFUNDED', 'DELIVERY_COMPLETED', 'ORDER_REJECTED'));
