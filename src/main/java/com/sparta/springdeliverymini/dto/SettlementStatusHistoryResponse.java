package com.sparta.springdeliverymini.dto;

import com.sparta.springdeliverymini.entity.SettlementStatus;
import com.sparta.springdeliverymini.entity.SettlementStatusHistory;

import java.time.LocalDateTime;

public record SettlementStatusHistoryResponse(
        Long id,
        SettlementStatus fromStatus, // 집계로 처음 만들어졌으면 null
        SettlementStatus toStatus,
        SettlementActorResponse actor, // 스케줄러가 집계했으면 null
        LocalDateTime changedAt) {

    public static SettlementStatusHistoryResponse from(SettlementStatusHistory history) {
        return new SettlementStatusHistoryResponse(
                history.getId(),
                history.getFromStatus(),
                history.getToStatus(),
                SettlementActorResponse.from(history.getActor()),
                history.getChangedAt());
    }
}
