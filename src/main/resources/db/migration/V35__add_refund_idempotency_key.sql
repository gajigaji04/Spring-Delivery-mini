-- 부분 환불 중복 방지: 응답을 받지 못한 관리자가 다시 눌러도 같은 환불은 1건
--   행 잠금은 결제액을 넘는 환불만 막고, 남은 금액 안에서 같은 환불이 두 번 되는 것은 막지 못함
--   주문처럼 환불 행에 직접 저장. 환불이 저장되면 키도 함께 남고 따로 지울 테이블이 없음
--   요청 내용(금액·사유)이 이미 환불 행에 있어 request_hash는 두지 않음
-- 기존 환불과 키 없이 보낸 환불은 NULL
ALTER TABLE payment_refunds ADD COLUMN idempotency_key varchar(64);

-- 키는 결제별로 구분
CREATE UNIQUE INDEX uk_payment_refunds_idempotency_key ON payment_refunds (payment_id, idempotency_key)
    WHERE idempotency_key IS NOT NULL;
