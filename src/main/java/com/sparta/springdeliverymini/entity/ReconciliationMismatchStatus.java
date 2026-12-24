package com.sparta.springdeliverymini.entity;

// 불일치 상태 (V33, V34)
//   OPEN ─ 다음 대사에서 일치 확인 ─▶ RESOLVED
//   OPEN ─ 관리자가 확인하고 닫음(메모 필수) ─▶ CLOSED (같은 내용이면 다시 열리지 않고, 금액이 달라지면 새로 기록)
public enum ReconciliationMismatchStatus {
    OPEN,
    RESOLVED,
    CLOSED
}
