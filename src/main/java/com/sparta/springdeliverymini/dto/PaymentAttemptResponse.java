package com.sparta.springdeliverymini.dto;

import com.sparta.springdeliverymini.entity.PaymentAttempt;
import com.sparta.springdeliverymini.entity.PaymentAttemptStatus;

import java.time.LocalDateTime;

public record PaymentAttemptResponse(Long id, Long orderId, String paymentKey, long amount, PaymentAttemptStatus status,
                                     int checkCount, String lastError, LocalDateTime requestedAt, String handledBy,
                                     LocalDateTime handledAt, String handleNote) {

    public static PaymentAttemptResponse from(PaymentAttempt a) {
        return new PaymentAttemptResponse(a.getId(), a.getOrder().getId(), a.getPaymentKey(), a.getAmount(),
                a.getStatus(), a.getCheckCount(), a.getLastError(), a.getRequestedAt(),
                a.getHandledBy() == null ? null : a.getHandledBy().getUsername(), a.getHandledAt(), a.getHandleNote());
    }
}
