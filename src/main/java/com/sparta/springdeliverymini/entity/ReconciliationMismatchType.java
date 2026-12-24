package com.sparta.springdeliverymini.entity;

import java.util.Arrays;
import java.util.List;

public enum ReconciliationMismatchType {
    PG_ONLY(ReconciliationKind.TOSS), // 토스는 돈을 받았는데 내부 결제가 없다
    INTERNAL_ONLY(ReconciliationKind.TOSS), // 내부 결제는 있는데 토스 승인이 없다. 받지 않은 돈을 정산할 수 있다
    AMOUNT_MISMATCH(ReconciliationKind.TOSS), // 승인 금액이 다르다
    BALANCE_MISMATCH(ReconciliationKind.TOSS), // 취소한 뒤 남은 금액이 다르다. 환불이 빠졌거나 더 환불했다

    SETTLEMENT_MISSING(ReconciliationKind.SETTLEMENT), // 판매가 있는데 정산이 없다
    SALES_MISMATCH(ReconciliationKind.SETTLEMENT), // 정산에 적힌 판매가 결제 합계와 다르다
    REFUND_MISMATCH(ReconciliationKind.SETTLEMENT), // 정산에 적힌 환불이 연결된 환불 합계와 다르다
    CARRYOVER_MISMATCH(ReconciliationKind.SETTLEMENT), // 이월받은 금액이 넘긴 금액과 다르다
    REFUND_NOT_DEDUCTED(ReconciliationKind.SETTLEMENT); // 환불이 다음 정산에서도 차감되지 않았다. 매장에 더 지급하게 된다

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
