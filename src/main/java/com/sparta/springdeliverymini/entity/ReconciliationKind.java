package com.sparta.springdeliverymini.entity;

public enum ReconciliationKind {
    TOSS, // 토스 거래와 내부 결제를 비교한다
    SETTLEMENT // 내부 결제와 정산 기록을 비교한다
}
