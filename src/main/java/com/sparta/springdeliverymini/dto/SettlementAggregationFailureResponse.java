package com.sparta.springdeliverymini.dto;

import com.sparta.springdeliverymini.entity.SettlementAggregationFailure;
import com.sparta.springdeliverymini.entity.SettlementAggregationFailureStatus;

import java.time.LocalDate;
import java.time.LocalDateTime;

public record SettlementAggregationFailureResponse(
        Long id,
        Long storeId,
        String storeName,
        LocalDate settlementDate,
        SettlementAggregationFailureStatus status,
        int failureCount,
        String lastError, // 예외 종류나 제약 조건 이름
        LocalDateTime firstFailedAt,
        LocalDateTime lastFailedAt,
        SettlementActorResponse lastFailedBy, // 스케줄러면 null
        LocalDateTime resolvedAt, // FAILED면 null
        SettlementActorResponse resolvedBy, // 스케줄러면 null
        Long settlementId) { // 재집계로 만든 정산. 없으면 null

    public static SettlementAggregationFailureResponse from(SettlementAggregationFailure failure) {
        return new SettlementAggregationFailureResponse(
                failure.getId(),
                failure.getStore().getId(),
                failure.getStore().getName(),
                failure.getSettlementDate(),
                failure.getStatus(),
                failure.getFailureCount(),
                failure.getLastError(),
                failure.getFirstFailedAt(),
                failure.getLastFailedAt(),
                SettlementActorResponse.from(failure.getLastFailedBy()),
                failure.getResolvedAt(),
                SettlementActorResponse.from(failure.getResolvedBy()),
                // id만 읽으므로 정산을 조회하지 않는다
                failure.getSettlement() == null ? null : failure.getSettlement().getId());
    }
}
