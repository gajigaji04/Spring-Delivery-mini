package com.sparta.springdeliverymini.entity;

// 불일치 종류 (V33)
public enum ReconciliationMismatchType {
    PG_ONLY,          // 토스에 받은 돈이 남아 있는데 내부 결제가 없음 → 고객 돈이 나갔는데 주문은 미결제
    INTERNAL_ONLY,    // 내부 결제는 있는데 토스에 승인된 결제가 없음 → 받지 않은 돈을 정산할 위험
    AMOUNT_MISMATCH,  // 승인 금액이 다름
    BALANCE_MISMATCH  // 취소·환불 뒤 남아야 할 금액이 다름 → 환불 누락 또는 초과 환불
}
