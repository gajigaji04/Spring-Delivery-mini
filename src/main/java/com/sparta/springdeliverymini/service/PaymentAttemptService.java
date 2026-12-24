package com.sparta.springdeliverymini.service;

import com.sparta.springdeliverymini.config.PaymentRecoveryProperties;
import com.sparta.springdeliverymini.dto.TossConfirmRequest;
import com.sparta.springdeliverymini.entity.PaymentAttempt;
import com.sparta.springdeliverymini.exception.ApiException;
import com.sparta.springdeliverymini.exception.ErrorCode;
import com.sparta.springdeliverymini.repository.PaymentAttemptRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;

// 토스 승인을 부르기 전후로 승인 시도를 저장한다.
// RECORDED와 COMPENSATED는 결제나 취소 요청과 같은 트랜잭션이어야 해서 PaymentService, PgCancelService가 바꾼다.
@Service
@RequiredArgsConstructor
public class PaymentAttemptService {

    private final PaymentAttemptRepository repository;
    private final PaymentRecoveryProperties properties;
    private final Clock clock;

    // 저장에 실패하면 예외가 나서 토스 승인도 부르지 않는다
    @Transactional
    public void begin(TossConfirmRequest request) {
        LocalDateTime now = LocalDateTime.now(clock).truncatedTo(ChronoUnit.MICROS);
        LocalDateTime nextCheckAt = now.plus(properties.initialDelay());
        if (repository.insertIfAbsent(request.orderId(), request.paymentKey(), request.tossOrderId(),
                request.amount(), nextCheckAt, now) == 1) {
            return;
        }
        PaymentAttempt attempt = repository.findByPaymentKeyForUpdate(request.paymentKey()).orElseThrow();
        if (!attempt.getPgOrderId().equals(request.tossOrderId())) {
            throw new ApiException(HttpStatus.BAD_REQUEST, ErrorCode.INVALID_PG_ORDER_ID,
                    "이 주문의 결제가 아닙니다. 결제를 다시 시작해 주세요.");
        }
        if (attempt.isCompensated()) {
            // 토스는 같은 멱등 키에 처음 승인 응답을 돌려주므로, 막지 않으면 취소된 결제를 기록하게 된다
            throw alreadyCompensated();
        }
        if (!attempt.isRecorded()) {
            attempt.reopen(nextCheckAt);
        }
    }

    @Transactional
    public void rejected(String paymentKey, String error) {
        repository.findByPaymentKeyForUpdate(paymentKey).filter(PaymentAttempt::isOpen)
                .ifPresent(attempt -> attempt.markRejected(error, LocalDateTime.now(clock)));
    }

    @Transactional
    public void unknown(String paymentKey, String error) {
        repository.findByPaymentKeyForUpdate(paymentKey).filter(PaymentAttempt::isOpen)
                .ifPresent(attempt -> attempt.markUnknown(error));
    }

    static ApiException alreadyCompensated() {
        return new ApiException(HttpStatus.BAD_REQUEST, ErrorCode.PG_PAYMENT_REJECTED,
                "결제 확인이 늦어져 취소된 결제입니다. 주문에서 다시 결제해 주세요.");
    }
}
