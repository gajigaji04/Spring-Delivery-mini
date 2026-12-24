package com.sparta.springdeliverymini.entity;

public enum OrderStatus {
    ORDER_REQUEST, // 결제 전
    ORDER_CANCELLED, // 고객 취소와 매장 거절. 거절이면 Order.rejection이 있다
    PAYMENT_COMPLETED, // 사장님 수락 대기
    ORDER_ACCEPTED,
    COOKING,
    DELIVERING,
    DELIVERY_COMPLETED
}
