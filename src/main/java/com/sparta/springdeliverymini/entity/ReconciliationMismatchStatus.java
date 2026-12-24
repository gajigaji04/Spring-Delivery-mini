package com.sparta.springdeliverymini.entity;

// RESOLVED는 다음 대사에서 일치한 경우, CLOSED는 관리자가 확인하고 닫은 경우다.
// 닫은 뒤에도 금액이 달라지면 새로 기록한다
public enum ReconciliationMismatchStatus {
    OPEN,
    RESOLVED,
    CLOSED
}
