package com.sparta.springdeliverymini.entity;

public enum SettlementAggregationFailureStatus {
    FAILED, // 정산이 없어 재집계해야 한다
    RESOLVED // 다시 집계했거나 집계할 대상이 없었다
}
