package com.sparta.springdeliverymini.service;

import com.sparta.springdeliverymini.config.PaymentRecoveryProperties;
import com.sparta.springdeliverymini.config.TossPaymentsProperties;
import com.sparta.springdeliverymini.entity.PaymentAttempt;
import com.sparta.springdeliverymini.entity.PaymentAttemptStatus;
import com.sparta.springdeliverymini.entity.PgProvider;
import com.sparta.springdeliverymini.exception.ApiException;
import com.sparta.springdeliverymini.exception.InvalidOrderStatusException;
import com.sparta.springdeliverymini.pg.TossApiException;
import com.sparta.springdeliverymini.pg.TossPayment;
import com.sparta.springdeliverymini.pg.TossPaymentsClient;
import com.sparta.springdeliverymini.pg.TossUnknownResultException;
import com.sparta.springdeliverymini.repository.PaymentAttemptRepository;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;

// 결과를 모르는 토스 승인을 조회로 확인해 결제로 기록하거나 돌려준다.
// 고객이 떠난 뒤 새로 청구하지 않도록 승인은 다시 부르지 않는다.
// 고객 재시도와 겹쳐도 같은 시도 행을 잠그고 판단하므로 기록과 취소 중 하나만 일어난다.
@Slf4j
@Component
public class PaymentRecoveryProcessor {

    static final String METRIC = "payment.recovery";

    private final PaymentAttemptRepository repository;
    private final PaymentService paymentService;
    private final PgCancelService pgCancelService;
    private final TossPaymentsClient tossPaymentsClient;
    private final PaymentRecoveryProperties properties;
    private final Clock clock;
    private final MeterRegistry meterRegistry;
    private final TransactionTemplate transaction;

    public PaymentRecoveryProcessor(PaymentAttemptRepository repository, PaymentService paymentService,
                                    PgCancelService pgCancelService, TossPaymentsClient tossPaymentsClient,
                                    PaymentRecoveryProperties properties, TossPaymentsProperties tossProperties,
                                    Clock clock, MeterRegistry meterRegistry,
                                    PlatformTransactionManager transactionManager) {
        properties.validateAgainst(tossProperties);
        this.repository = repository;
        this.paymentService = paymentService;
        this.pgCancelService = pgCancelService;
        this.tossPaymentsClient = tossPaymentsClient;
        this.properties = properties;
        this.clock = clock;
        this.meterRegistry = meterRegistry;
        this.transaction = new TransactionTemplate(transactionManager);
        for (String result : List.of("recorded", "compensated", "rejected", "retry", "review")) {
            meterRegistry.counter(METRIC, "result", result);
        }
        Gauge.builder("payment.attempts.oldest.open.age.seconds", repository, r -> {
                    LocalDateTime oldest = r.findOldestOpenRequestedAt();
                    return oldest == null ? 0 : Math.max(0, Duration.between(oldest, LocalDateTime.now(clock)).toSeconds());
                })
                .description("결과가 정해지지 않은 승인 시도 중 가장 오래된 것의 경과 시간")
                .register(meterRegistry);
        Gauge.builder("payment.attempts.needs.review", repository,
                        r -> r.countByStatus(PaymentAttemptStatus.NEEDS_REVIEW))
                .description("자동으로 판단하지 못해 운영자 확인이 필요한 승인 시도 수")
                .register(meterRegistry);
    }

    // 트랜잭션 밖에서 토스를 부르는 동안 쓸 값
    record Claimed(Long id, Long orderId, PgProvider provider, String paymentKey, String pgOrderId, long amount,
                   LocalDateTime requestedAt) {
    }

    public int processDue() {
        if (!tossPaymentsClient.enabled()) {
            return 0;
        }
        List<Claimed> claimed = transaction.execute(status -> {
            LocalDateTime now = LocalDateTime.now(clock);
            return repository.findDueForUpdate(now, properties.batchSize()).stream()
                    .map(attempt -> {
                        attempt.claim(now.plus(properties.lease()));
                        return new Claimed(attempt.getId(), attempt.getOrder().getId(), attempt.getPgProvider(),
                                attempt.getPaymentKey(), attempt.getPgOrderId(), attempt.getAmount(),
                                attempt.getRequestedAt());
                    })
                    .toList();
        });
        for (Claimed attempt : claimed) {
            try {
                recover(attempt);
            } catch (RuntimeException e) {
                // 한 건 때문에 나머지를 멈추지 않는다. 임대가 끝나면 다시 확인한다
                log.error("승인 시도 복구 실패 attemptId={}", attempt.id(), e);
            }
        }
        return claimed.size();
    }

    private void recover(Claimed attempt) {
        TossPayment current;
        try {
            current = tossPaymentsClient.getPayment(attempt.paymentKey());
        } catch (TossApiException e) {
            // 조회가 거절됐다고 승인이 안 된 것은 아니다
            inconclusive(attempt, "조회 거절 status=" + e.httpStatus() + ", code=" + e.code());
            return;
        } catch (TossUnknownResultException e) {
            inconclusive(attempt, e.getMessage());
            return;
        }

        if (current.isDone()) {
            settleApproved(attempt, current);
        } else if (current.isClosedWithoutApproval()) {
            update(attempt, a -> a.markRejected("조회 결과 " + current.status(), LocalDateTime.now(clock)));
            count("rejected");
            log.info("승인되지 않은 결제로 확인 attemptId={}, status={}", attempt.id(), current.status());
        } else if (current.isCanceled()) {
            // 토스 관리자 화면에서 직접 취소한 경우
            update(attempt, a -> a.markCompensated(LocalDateTime.now(clock)));
            count("compensated");
        } else if (TossPayment.PARTIAL_CANCELED.equals(current.status())) {
            review(attempt, "기록 없는 결제가 부분 취소됨");
        } else {
            inconclusive(attempt, "아직 승인되지 않음 status=" + current.status());
        }
    }

    private void settleApproved(Claimed attempt, TossPayment approved) {
        if (!attempt.pgOrderId().equals(approved.orderId()) || approved.totalAmount() == null
                || approved.totalAmount() != attempt.amount()) {
            review(attempt, "승인 내용이 시도와 다름 approvedAmount=" + approved.totalAmount());
            return;
        }
        if (attempt.requestedAt().plus(properties.recordWithin()).isBefore(LocalDateTime.now(clock))) {
            compensate(attempt, "결제 확인 지연으로 취소");
            return;
        }
        try {
            paymentService.recordRecoveredTossPayment(attempt.orderId(), approved);
            count("recorded");
            log.info("누락된 승인을 결제로 기록 attemptId={}, orderId={}", attempt.id(), attempt.orderId());
        } catch (ApiException | InvalidOrderStatusException e) {
            // 고객 재시도가 먼저 기록한 결제라면 requestCompensation이 취소하지 않는다
            compensate(attempt, "주문 상태 변경으로 결제 취소");
        }
    }

    private void compensate(Claimed attempt, String reason) {
        if (pgCancelService.requestCompensation(attempt.provider(), attempt.paymentKey(), attempt.amount(), reason)) {
            count("compensated");
            log.warn("누락된 승인을 보상 취소 attemptId={}, orderId={}, reason={}", attempt.id(), attempt.orderId(), reason);
        }
    }

    private void inconclusive(Claimed attempt, String error) {
        boolean gaveUp = transaction.execute(status -> findOpen(attempt).map(a -> {
            LocalDateTime next = LocalDateTime.now(clock).plus(properties.backoff(a.getCheckCount() + 1));
            a.markInconclusive(error, next, properties.maxChecks());
            return !a.isOpen();
        }).orElse(false));
        if (gaveUp) {
            count("review");
            log.error("승인 결과를 끝내 확인하지 못함. 운영자 확인 필요 attemptId={}, error={}", attempt.id(), error);
        } else {
            count("retry");
            log.warn("승인 결과 미확인, 다시 확인 예정 attemptId={}, error={}", attempt.id(), error);
        }
    }

    private void review(Claimed attempt, String error) {
        update(attempt, a -> a.markNeedsReview(error));
        count("review");
        log.error("승인 시도 자동 처리 불가. 운영자 확인 필요 attemptId={}, error={}", attempt.id(), error);
    }

    private void update(Claimed attempt, Consumer<PaymentAttempt> change) {
        transaction.executeWithoutResult(status -> findOpen(attempt).ifPresent(change));
    }

    // 토스를 조회하는 사이 고객 재시도로 이미 끝난 시도는 건드리지 않는다
    private Optional<PaymentAttempt> findOpen(Claimed attempt) {
        return repository.findByPaymentKeyForUpdate(attempt.paymentKey()).filter(PaymentAttempt::isOpen);
    }

    private void count(String result) {
        meterRegistry.counter(METRIC, "result", result).increment();
    }
}
