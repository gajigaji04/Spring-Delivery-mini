-- backoffice 전용 DB 계정의 권한 — 스키마 소유자로 실행. 여러 번 실행해도 결과가 같음
-- 계정 생성과 실행 방법은 docs/egovframe-adoption.md "실행"
--
-- Flyway에 넣지 않은 이유: 계정은 DB 서버마다 따로 만들고 비밀번호가 필요함 → 계정이 없는 곳에서 기존 앱의 기동까지 실패함
-- 필요한 것만 하나씩 허용 → 코드에 실수가 있어도 주문·결제·정산은 바뀌지 않고, 비밀번호 해시 같은 컬럼은 읽지 못함
-- 새 조회 기능을 만들면 필요한 테이블·컬럼을 여기에 추가하고 다시 실행

GRANT USAGE ON SCHEMA public TO delivery_backoffice;

-- 스키마 버전 확인
GRANT SELECT ON flyway_schema_history TO delivery_backoffice;

-- 역할 확인(토큰 인증), 통계, 통합 검색, 처리 이력
-- 비밀번호 해시·이메일·배송 주소·요청사항·PG 결제 키는 어느 기능에도 필요 없어 주지 않음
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

-- 공통코드 — DELETE와 코드 값(group_code, code) UPDATE는 주지 않음 (V26: 삭제 대신 사용 안 함)
GRANT SELECT, INSERT ON common_code_groups, common_codes TO delivery_backoffice;
GRANT UPDATE (name, description, version, updated_at, updated_by) ON common_code_groups TO delivery_backoffice;
GRANT UPDATE (name, sort_order, enabled, version, updated_at, updated_by) ON common_codes TO delivery_backoffice;
