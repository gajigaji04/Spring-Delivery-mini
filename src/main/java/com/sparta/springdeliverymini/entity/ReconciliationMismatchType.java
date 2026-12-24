package com.sparta.springdeliverymini.entity;

import java.util.Arrays;
import java.util.List;

// 불일치 종류 (V33 토스 대사, V34 정산 대사)
public enum ReconciliationMismatchType {
    PG_ONLY(ReconciliationKind.TOSS),          // 토스에 받은 돈이 남아 있는데 내부 결제가 없음 → 고객 돈이 나갔는데 주문은 미결제
    INTERNAL_ONLY(ReconciliationKind.TOSS),    // 내부 결제는 있는데 토스에 승인된 결제가 없음 → 받지 않은 돈을 정산할 위험
    AMOUNT_MISMATCH(ReconciliationKind.TOSS),  // 승인 금액이 다름
    BALANCE_MISMATCH(ReconciliationKind.TOSS), // 취소·환불 뒤 남아야 할 금액이 다름 → 환불 누락 또는 초과 환불

    SETTLEMENT_MISSING(ReconciliationKind.SETTLEMENT),  // 판매가 있는데 정산이 없음 → 매장이 돈을 못 받음
    SALES_MISMATCH(ReconciliationKind.SETTLEMENT),      // 정산에 적힌 판매가 실제 결제 합계와 다름
    REFUND_MISMATCH(ReconciliationKind.SETTLEMENT),     // 정산에 적힌 환불 차감이 연결된 환불 합계와 다름
    CARRYOVER_MISMATCH(ReconciliationKind.SETTLEMENT),  // 이월받은 금액이 넘긴 정산의 이월액과 다름
    REFUND_NOT_DEDUCTED(ReconciliationKind.SETTLEMENT); // 환불이 다음 정산에서도 차감되지 않음 → 매장에 더 지급

    private final ReconciliationKind kind;

    ReconciliationMismatchType(ReconciliationKind kind) {
        this.kind = kind;
    }

    public ReconciliationKind kind() {
        return kind;
    }

    public static List<ReconciliationMismatchType> of(ReconciliationKind kind) {
        return Arrays.stream(values()).filter(type -> type.kind == kind).toList();
    }
}
