-- 주문 생성 중복 방지 — 같은 Idempotency-Key의 주문은 회원마다 1건
--   결제(payment_idempotency_keys, V14)와 달리 주문 행에 직접 저장
--     - 주문이 저장되면 키도 반드시 함께 남고, 따로 지울 테이블·보관 기간이 필요 없음
--     - Redis를 쓰지 않음 → Redis 장애가 주문 생성에 영향을 주지 않음
-- request_hash : 요청 내용(메뉴·수량·주소·요청사항)의 SHA-256 → 같은 키에 다른 주문이면 422
-- 기존 주문과 키 없이 보낸 주문은 둘 다 NULL (기존 행은 바꾸지 않음)
ALTER TABLE orders
    ADD COLUMN idempotency_key varchar(64),
    ADD COLUMN request_hash    varchar(64);

ALTER TABLE orders ADD CONSTRAINT orders_idempotency_check
    CHECK ((idempotency_key IS NULL) = (request_hash IS NULL));

-- 키는 회원별로 구분 (다른 회원이 같은 키를 써도 서로 영향 없음). 키가 있는 주문만 담는 부분 인덱스
CREATE UNIQUE INDEX uk_orders_user_idempotency_key ON orders (user_id, idempotency_key)
    WHERE idempotency_key IS NOT NULL;
