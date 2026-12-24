-- 정산 대사 + 운영자 처리 기록 (docs/settlement-policy.md 12장, docs/database.md V34)
-- 1. 대사 실행에 종류 추가 — 기존 행은 모두 토스 대사
ALTER TABLE reconciliation_runs ADD COLUMN kind varchar(20) NOT NULL DEFAULT 'TOSS';
ALTER TABLE reconciliation_runs ALTER COLUMN kind DROP DEFAULT;
ALTER TABLE reconciliation_runs ADD CONSTRAINT ck_reconciliation_runs_kind CHECK (kind IN ('TOSS', 'SETTLEMENT'));
-- 비교 대상이 토스만이 아니게 됨 (정산 대사에서는 정산 기록의 금액)
ALTER TABLE reconciliation_runs RENAME COLUMN pg_approved_amount TO compared_approved_amount;
ALTER TABLE reconciliation_runs RENAME COLUMN pg_canceled_amount TO compared_canceled_amount;
DROP INDEX idx_reconciliation_runs_date;
CREATE INDEX idx_reconciliation_runs_kind_date ON reconciliation_runs (kind, target_date, status);

-- 2. 불일치 — 대상 키는 토스 결제 키 또는 "매장 id:날짜"
ALTER TABLE reconciliation_mismatches RENAME COLUMN payment_key TO reference_key;
ALTER TABLE reconciliation_mismatches RENAME COLUMN pg_amount TO compared_amount;
ALTER TABLE reconciliation_mismatches
    ADD COLUMN store_id        bigint,
    ADD COLUMN settlement_date date,
    ADD COLUMN detail          varchar(500),
    ADD COLUMN handled_by      bigint,
    ADD COLUMN handle_note     varchar(500),
    ADD CONSTRAINT fk_reconciliation_mismatches_handled_by FOREIGN KEY (handled_by) REFERENCES users (id);
ALTER TABLE reconciliation_mismatches
    DROP CONSTRAINT ck_reconciliation_mismatches_type,
    DROP CONSTRAINT ck_reconciliation_mismatches_status,
    DROP CONSTRAINT ck_reconciliation_mismatches_resolved;
ALTER TABLE reconciliation_mismatches
    ADD CONSTRAINT ck_reconciliation_mismatches_type CHECK (
        type IN ('PG_ONLY', 'INTERNAL_ONLY', 'AMOUNT_MISMATCH', 'BALANCE_MISMATCH',
                 'SETTLEMENT_MISSING', 'SALES_MISMATCH', 'REFUND_MISMATCH', 'CARRYOVER_MISMATCH', 'REFUND_NOT_DEDUCTED')),
    -- RESOLVED: 다음 대사에서 일치 확인(자동) / CLOSED: 관리자가 확인하고 닫음 (처리자·메모 필수)
    ADD CONSTRAINT ck_reconciliation_mismatches_status CHECK (status IN ('OPEN', 'RESOLVED', 'CLOSED')),
    ADD CONSTRAINT ck_reconciliation_mismatches_resolved CHECK ((status = 'OPEN') = (resolved_at IS NULL)),
    ADD CONSTRAINT ck_reconciliation_mismatches_closed CHECK (
        (status = 'CLOSED') = (handled_by IS NOT NULL) AND (status = 'CLOSED') = (handle_note IS NOT NULL));
-- 같은 불일치를 관리자가 이미 닫았는지 확인용
CREATE INDEX idx_reconciliation_mismatches_closed ON reconciliation_mismatches (reference_key, type, id)
    WHERE status = 'CLOSED';

-- 3. 자동으로 판단하지 못한 승인 시도의 운영자 처리 (다시 확인 / 닫기)
ALTER TABLE payment_attempts
    ADD COLUMN handled_by  bigint,
    ADD COLUMN handled_at  timestamp(6),
    ADD COLUMN handle_note varchar(500),
    ADD CONSTRAINT fk_payment_attempts_handled_by FOREIGN KEY (handled_by) REFERENCES users (id);
ALTER TABLE payment_attempts
    DROP CONSTRAINT ck_payment_attempts_status,
    DROP CONSTRAINT ck_payment_attempts_completed;
ALTER TABLE payment_attempts
    ADD CONSTRAINT ck_payment_attempts_status CHECK (
        status IN ('REQUESTED', 'UNKNOWN', 'RECORDED', 'REJECTED', 'COMPENSATED', 'NEEDS_REVIEW', 'CLOSED')),
    ADD CONSTRAINT ck_payment_attempts_completed CHECK (
        (status IN ('RECORDED', 'REJECTED', 'COMPENSATED', 'CLOSED')) = (completed_at IS NOT NULL)),
    ADD CONSTRAINT ck_payment_attempts_closed CHECK (
        status <> 'CLOSED' OR (handled_by IS NOT NULL AND handled_at IS NOT NULL AND handle_note IS NOT NULL)),
    ADD CONSTRAINT ck_payment_attempts_handled CHECK ((handled_by IS NULL) = (handled_at IS NULL));
