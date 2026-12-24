package com.sparta.springdeliverymini.entity;

// 종류를 추가하면 event_type CHECK도 새 마이그레이션으로 바꿔야 한다
public enum OutboxEventType {
    PAYMENT_COMPLETED,
    PAYMENT_REFUNDED, // 배달완료 후 관리자 환불
    DELIVERY_COMPLETED,
    ORDER_REJECTED, // 매장 거절. 결제도 취소된다
    ORDER_CANCELLED // 결제한 주문의 고객 취소
}
