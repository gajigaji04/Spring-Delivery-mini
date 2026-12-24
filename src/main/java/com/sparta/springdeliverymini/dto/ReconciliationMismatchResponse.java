package com.sparta.springdeliverymini.dto;

import com.sparta.springdeliverymini.entity.ReconciliationKind;
import com.sparta.springdeliverymini.entity.ReconciliationMismatch;
import com.sparta.springdeliverymini.entity.ReconciliationMismatchStatus;
import com.sparta.springdeliverymini.entity.ReconciliationMismatchType;

import java.time.LocalDate;
import java.time.LocalDateTime;

// referenceKey: 토스 결제 키, 정산 대사는 "매장 id:날짜"
// comparedAmount: 토스 금액, 정산 대사는 정산에 적힌 금액
public record ReconciliationMismatchResponse(Long id, ReconciliationKind kind, ReconciliationMismatchType type,
                                             ReconciliationMismatchStatus status, String referenceKey, Long orderId,
                                             Long storeId, String storeName, LocalDate settlementDate,
                                             Long internalAmount, Long comparedAmount, String detail,
                                             LocalDate firstFoundDate, LocalDateTime firstFoundAt,
                                             LocalDateTime lastCheckedAt, LocalDateTime resolvedAt, String handledBy,
                                             String handleNote) {

    public static ReconciliationMismatchResponse from(ReconciliationMismatch m, String storeName) {
        return new ReconciliationMismatchResponse(m.getId(), m.getType().kind(), m.getType(), m.getStatus(),
                m.getReferenceKey(), m.getOrderId(), m.getStoreId(), storeName, m.getSettlementDate(),
                m.getInternalAmount(), m.getComparedAmount(), m.getDetail(), m.getFirstRun().getTargetDate(),
                m.getFirstRun().getFinishedAt(), m.getLastRun().getFinishedAt(), m.getResolvedAt(),
                m.getHandledBy() == null ? null : m.getHandledBy().getUsername(), m.getHandleNote());
    }
}
