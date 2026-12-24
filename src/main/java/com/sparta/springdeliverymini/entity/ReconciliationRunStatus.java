package com.sparta.springdeliverymini.entity;

// 대사 실행 결과 (V33) — FAILED면 불일치를 판정하지 않음 (일부만 받은 자료로 비교하면 정상 결제가 누락으로 보임)
public enum ReconciliationRunStatus {
    COMPLETED,
    FAILED
}
