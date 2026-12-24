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
import java.util.function.Consumer;

// 결과를 모르는 PG 승인 자동 복구 (V32) — 끝나지 않은 payment_attempts를 토스 조회로 확인해 결론을 냄
//
// 판단
// - 승인됨 + 주문이 아직 결제 전 + record-within 안  → 결제 기록 (고객이 정상 결제한 것과 같음, 알림 이벤트 포함)
// - 승인됨 + 기록할 수 없음(주문 취소·다른 결제로 결제됨)·너무 늦음 → 보상 취소
// - 승인됨 + 주문번호·금액이 시도와 다름             → 자동으로 고치지 않고 NEEDS_REVIEW
// - 거절·만료 → REJECTED / 이미 전액 취소됨 → COMPENSATED / 아직 모름 → 백오프 후 다시 확인
//
// 토스 승인은 부르지 않고 조회만 함: 고객이 떠난 뒤 서버가 새로 청구하는 일이 없도록
// (승인되지 않은 결제는 토스에서 만료되어 청구되지 않음)
//
// 동시 실행: 행을 SKIP LOCKED + 임대로 나눠 가짐 → 여러 인스턴스가 함께 돌아도 됨. 토스 호출은 트랜잭션 밖에서.
// 고객의 재시도와 겹쳐도 결제 기록·보상 취소가 같은 시도 행을 잠그고 판단하므로 결론은 하나 (entity.PaymentAttempt)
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
            meterRegistry.counter(METRIC, "result", result); // 처음부터 0으로 노출
        }
        // 수집할 때마다 DB에서 셈 (event.OutboxMetrics와 같은 이유: 재시작·여러 인스턴스에도 같은 값)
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

    // 가져간 행의 스냅샷 — 트랜잭션 밖(외부 호출)에서는 엔티티 대신 이 값만 씀
    record Claimed(Long id, Long orderId, PgProvider provider, String paymentKey, String pgOrderId, long amount,
                   LocalDateTime requestedAt) {
    }

    // 확인할 때가 된 시도를 batch-size만큼 처리, 처리한 건수 반환
    public int processDue() {
        if (!tossPaymentsClient.enabled()) {
            return 0; // 키가 없으면 조회할 수 없음 — 확인 횟수를 헛되이 쓰지 않음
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
                // DB 장애 등 — 한 건 때문에 나머지를 멈추지 않음. 임대가 끝나면 다시 확인
                log.error("승인 시도 복구 실패 — 임대 만료 후 다시 확인 attemptId={}", attempt.id(), e);
            }
        }
        return claimed.size();
    }

    private void recover(Claimed attempt) {
        TossPayment current;
        try {
            current = tossPaymentsClient.getPayment(attempt.paymentKey());
        } catch (TossApiException e) {
            // 조회 거절(키 오류·결제 없음 등)은 "승인되지 않았다"는 증거가 아님 → 다시 확인하다 운영자에게 넘김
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
            // 토스 관리자 화면 등에서 이미 전액 취소됨 — 돌려줄 돈이 없음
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
            // 주문 취소·이미 결제됨. 고객 재시도가 같은 결제를 먼저 기록한 경우는 requestCompensation이 걸러 냄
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
        boolean[] review = {false};
        update(attempt, a -> {
            LocalDateTime next = LocalDateTime.now(clock).plus(properties.backoff(a.getCheckCount() + 1));
            a.markInconclusive(error, next, properties.maxChecks());
            review[0] = !a.isOpen();
        });
        count(review[0] ? "review" : "retry");
        if (review[0]) {
            log.error("승인 결과를 끝내 확인하지 못함 — 운영자 확인 필요 attemptId={}, error={}", attempt.id(), error);
        } else {
            log.warn("승인 결과 미확인 — 다시 확인 예정 attemptId={}, error={}", attempt.id(), error);
        }
    }

    private void review(Claimed attempt, String error) {
        update(attempt, a -> a.markNeedsReview(error));
        count("review");
        log.error("승인 시도 자동 처리 불가 — 운영자 확인 필요 attemptId={}, error={}", attempt.id(), error);
    }

    // 조회하는 사이 고객 재시도가 결론을 냈으면 덮어쓰지 않음
    private void update(Claimed attempt, Consumer<PaymentAttempt> change) {
        transaction.executeWithoutResult(status -> repository.findByPaymentKeyForUpdate(attempt.paymentKey())
                .filter(PaymentAttempt::isOpen).ifPresent(change));
    }

    private void count(String result) {
        meterRegistry.counter(METRIC, "result", result).increment();
    }
}
