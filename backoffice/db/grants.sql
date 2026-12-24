-- backoffice 전용 DB 계정의 권한. 스키마 소유자로 실행하고 여러 번 실행해도 된다.
--
-- 필요한 것만 허용해 코드에 실수가 있어도 주문이나 결제를 바꾸지 못하고 비밀번호 해시도 읽지 못한다.
-- 계정이 없는 DB에서는 기존 앱까지 기동하지 못하므로 Flyway에는 넣지 않았다.
-- 조회 기능을 추가하면 필요한 테이블과 컬럼을 여기에 넣고 다시 실행한다.

GRANT USAGE ON SCHEMA public TO delivery_backoffice;

-- 스키마 버전 확인
GRANT SELECT ON flyway_schema_history TO delivery_backoffice;

-- 역할 확인, 통계, 검색, 처리 이력에 쓴다. 비밀번호 해시, 이메일, 주소, 결제 키는 필요 없어 주지 않는다
GRANT SELECT (id, username, role, created_at) ON users TO delivery_backoffice;
GRANT SELECT (id, owner_id, name, created_at) ON stores TO delivery_backoffice;
GRANT SELECT (id, user_id, store_id, total_price, status, created_at) ON orders TO delivery_backoffice;
GRANT SELECT (id, order_id, amount, fee_amount, status, paid_at) ON payments TO delivery_backoffice;
GRANT SELECT (id, payment_id, amount, fee_amount, reason, refunded_at, refunded_by) ON payment_refunds TO delivery_backoffice;

-- 처리 이력
GRANT SELECT (id, store_id, settlement_date) ON settlements TO delivery_backoffice;
GRANT SELECT (id, settlement_id, to_status, actor_user_id, changed_at) ON settlement_status_histories TO delivery_backoffice;
GRANT SELECT (id, store_id, previous_rate, new_rate, changed_by, changed_at) ON store_fee_rate_histories TO delivery_backoffice;
GRANT SELECT (id, user_id, business_name, status, reject_reason, decided_at, decided_by) ON owner_applications TO delivery_backoffice;

-- 공통코드는 삭제하지 않고 코드 값도 바꾸지 않으므로 그 권한은 주지 않는다
GRANT SELECT, INSERT ON common_code_groups, common_codes TO delivery_backoffice;
GRANT UPDATE (name, description, version, updated_at, updated_by) ON common_code_groups TO delivery_backoffice;
GRANT UPDATE (name, sort_order, enabled, version, updated_at, updated_by) ON common_codes TO delivery_backoffice;
