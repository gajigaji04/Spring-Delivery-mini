package com.sparta.springdeliverymini.dto;

import com.sparta.springdeliverymini.entity.ReconciliationMismatch;
import com.sparta.springdeliverymini.entity.ReconciliationMismatchStatus;
import com.sparta.springdeliverymini.entity.ReconciliationMismatchType;

import java.time.LocalDate;
import java.time.LocalDateTime;

// 토스 대사 불일치 (V33) — paymentKey는 토스 관리자 화면에서 결제를 찾는 데 필요 (시크릿 키 없이는 쓸 수 없는 식별자)
public record ReconciliationMismatchResponse(Long id, ReconciliationMismatchType type,
                                             ReconciliationMismatchStatus status, String paymentKey, Long orderId,
                                             Long internalAmount, Long pgAmount, LocalDate firstFoundDate,
                                             LocalDateTime firstFoundAt, LocalDateTime lastCheckedAt,
                                             LocalDateTime resolvedAt) {

    public static ReconciliationMismatchResponse from(ReconciliationMismatch m) {
        return new ReconciliationMismatchResponse(m.getId(), m.getType(), m.getStatus(), m.getPaymentKey(),
                m.getOrderId(), m.getInternalAmount(), m.getPgAmount(), m.getFirstRun().getTargetDate(),
                m.getFirstRun().getFinishedAt(), m.getLastRun().getFinishedAt(), m.getResolvedAt());
    }
}
