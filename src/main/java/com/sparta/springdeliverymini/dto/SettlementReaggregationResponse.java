package com.sparta.springdeliverymini.dto;

import com.sparta.springdeliverymini.service.SettlementAggregationService.Outcome;
import com.sparta.springdeliverymini.service.SettlementAggregationService.StoreResult;

import java.time.LocalDate;
import java.util.List;

public record SettlementReaggregationResponse(
        LocalDate date,
        int created,
        int skipped, // 이미 정산이 있거나 집계할 대상이 없는 매장
        int failed, // 다시 실패한 매장. 실패 기록에 남는다
        List<StoreItem> results) {

    public record StoreItem(
            Long storeId,
            Outcome outcome,
            Long settlementId, // CREATED일 때만 있다
            String error) { // FAILED일 때만 있다
    }

    public static SettlementReaggregationResponse of(LocalDate date, List<StoreResult> results) {
        int created = 0;
        int skipped = 0;
        int failed = 0;
        for (StoreResult result : results) {
            switch (result.outcome()) {
                case CREATED -> created++;
                case FAILED -> failed++;
                default -> skipped++;
            }
        }
        return new SettlementReaggregationResponse(date, created, skipped, failed,
                results.stream()
                        .map(r -> new StoreItem(r.storeId(), r.outcome(), r.settlementId(), r.error()))
                        .toList());
    }
}
