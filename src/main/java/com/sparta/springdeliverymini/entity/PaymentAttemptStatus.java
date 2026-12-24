package com.sparta.springdeliverymini.entity;

// REQUESTED와 UNKNOWN은 아직 결과를 모르는 상태이고 복구 작업이 확인한다.
//
// RECORDED: 결제를 기록했다
// REJECTED: PG가 거절했거나 만료됐다
// COMPENSATED: 승인됐지만 돌려주기로 했다. 이후 이 결제 키는 기록할 수 없다
// NEEDS_REVIEW: 자동으로 판단할 수 없어 관리자가 확인해야 한다
// CLOSED: 관리자가 확인하고 닫았다
public enum PaymentAttemptStatus {
    REQUESTED,
    UNKNOWN,
    RECORDED,
    REJECTED,
    COMPENSATED,
    NEEDS_REVIEW,
    CLOSED
}
