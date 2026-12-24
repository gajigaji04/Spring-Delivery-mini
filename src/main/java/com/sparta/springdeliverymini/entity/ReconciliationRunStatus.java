package com.sparta.springdeliverymini.entity;

// 일부만 받은 자료로 비교하면 정상 결제가 누락으로 보이므로 FAILED면 불일치를 판단하지 않는다
public enum ReconciliationRunStatus {
    COMPLETED,
    FAILED
}
