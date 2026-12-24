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

// PG 승인 시도 기록 (V32) — 토스 승인 호출 앞뒤의 짧은 트랜잭션
// RECORDED·COMPENSATED는 여기서 바꾸지 않음: 결제 행·보상 취소 요청과 같은 트랜잭션이어야 하므로
// PaymentService·PgCancelService가 직접 바꿈
@Service
@RequiredArgsConstructor
public class PaymentAttemptService {

    private final PaymentAttemptRepository repository;
    private final PaymentRecoveryProperties properties;
    private final Clock clock;

    // 승인 호출 직전 — 반환되면 이미 커밋된 상태라 이후 서버가 죽어도 복구 작업이 찾을 수 있음
    // 저장에 실패하면 예외 → 토스 승인을 부르지 않음 (기록 없는 승인을 만들지 않기 위해)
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
            // 토스는 같은 멱등 키에 처음 승인 응답을 그대로 돌려줌 → 막지 않으면 취소된 결제를 승인된 것으로 기록하게 됨
            throw alreadyCompensated();
        }
        if (!attempt.isRecorded()) { // 동시에 온 같은 요청이 방금 기록했다면 그대로 둠 (기록 단계에서 처음 결과를 돌려줌)
            attempt.reopen(nextCheckAt);
        }
    }

    // 토스가 명확히 거절 — 동시에 온 같은 요청이 먼저 결론을 냈으면 그대로 둠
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
