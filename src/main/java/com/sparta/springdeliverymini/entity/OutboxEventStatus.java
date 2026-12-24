package com.sparta.springdeliverymini.entity;

// maxAttempts번 실패하면 FAILED로 끝나고, 관리자가 재발행하면 PENDING으로 돌아간다
public enum OutboxEventStatus {
    PENDING,
    PUBLISHED,
    FAILED
}
