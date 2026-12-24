package com.sparta.springdeliverymini.entity;

// 대사 종류 (V34)
public enum ReconciliationKind {
    TOSS,       // 토스 거래 ↔ 내부 결제 (토스 승인·취소 시각 기준)
    SETTLEMENT  // 내부 결제·환불 ↔ 정산 기록 (배달완료 시각 기준)
}
