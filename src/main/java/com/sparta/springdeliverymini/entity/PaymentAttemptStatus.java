package com.sparta.springdeliverymini.entity;

// PG 승인 시도 상태 (V32, PaymentAttempt)
//   REQUESTED ─ 응답 시간 초과 등 ─▶ UNKNOWN
//   REQUESTED·UNKNOWN ─ 결제 기록 ─▶ RECORDED
//   REQUESTED·UNKNOWN ─ PG가 거절·만료 ─▶ REJECTED (같은 결제 키로 다시 승인을 요청하면 REQUESTED)
//   REQUESTED·UNKNOWN ─ 승인됐지만 돌려주기로 함 ─▶ COMPENSATED (이후 이 결제 키는 기록할 수 없음)
//   REQUESTED·UNKNOWN ─ 자동으로 판단할 수 없음 ─▶ NEEDS_REVIEW (운영자 확인 대상)
//   NEEDS_REVIEW ─ 관리자가 다시 확인 요청 ─▶ UNKNOWN / 관리자가 확인하고 닫음(메모 필수) ─▶ CLOSED (V34)
public enum PaymentAttemptStatus {
    REQUESTED,
    UNKNOWN,
    RECORDED,
    REJECTED,
    COMPENSATED,
    NEEDS_REVIEW,
    CLOSED
}
