package com.sparta.springdeliverymini.entity;

// max-attempts번 실패하면 FAILED로 끝나고 운영자가 확인해야 한다
public enum PgCancelStatus {
    PENDING,
    DONE,
    FAILED
}
