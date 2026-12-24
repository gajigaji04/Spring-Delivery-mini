package com.sparta.springdeliverymini.entity;

// CANCELLED는 배달 전 취소라 정산 대상이 아니다.
// PARTIALLY_REFUNDED와 REFUNDED는 배달완료 후 환불이고 다음 정산에서 차감한다
public enum PaymentStatus {
    COMPLETED,
    CANCELLED,
    PARTIALLY_REFUNDED,
    REFUNDED
}
