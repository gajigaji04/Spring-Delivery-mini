package com.sparta.springdeliverymini.service;

import com.sparta.springdeliverymini.config.TossPaymentsProperties;
import com.sparta.springdeliverymini.entity.PgCancelRequest;
import com.sparta.springdeliverymini.entity.PgCancelStatus;
import com.sparta.springdeliverymini.pg.TossApiException;
import com.sparta.springdeliverymini.pg.TossPayment;
import com.sparta.springdeliverymini.pg.TossPaymentsClient;
import com.sparta.springdeliverymini.pg.TossUnknownResultException;
import com.sparta.springdeliverymini.repository.PgCancelRequestRepository;
import io.micrometer.core.instrument.MeterRegistry;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;

// pg_cancel_requests에 쌓인 취소를 토스에 요청한다. 커밋 직후 한 번 시도하고, 실패하면 주기 작업이 다시 시도한다.
//
// - 토스를 부르는 동안 행을 잠그지 않는다. 대신 임대 시각을 미뤄 다른 작업자가 가져가지 못하게 한다.
// - 두 번째 시도부터는 토스 잔액을 먼저 본다. 목표 잔액 이하면 이미 취소된 것이라 다시 보내지 않는다.
// - 멱등 키는 시도마다 바꾼다. 토스는 같은 키에 오류 응답도 15일 동안 똑같이 돌려주기 때문이다.
@Slf4j
@Component
public class PgCancelProcessor {

    static final String METRIC = "pg.cancel.attempts";

    private final PgCancelRequestRepository repository;
    private final TossPaymentsClient tossPaymentsClient;
    private final TossPaymentsProperties properties;
    private final Clock clock;
    private final MeterRegistry meterRegistry;
    private final TransactionTemplate requiresNew;

    public PgCancelProcessor(PgCancelRequestRepository repository, TossPaymentsClient tossPaymentsClient,
                             TossPaymentsProperties properties, Clock clock, MeterRegistry meterRegistry,
                             PlatformTransactionManager transactionManager) {
        this.repository = repository;
        this.tossPaymentsClient = tossPaymentsClient;
        this.properties = properties;
        this.clock = clock;
        this.meterRegistry = meterRegistry;
        // 부르는 쪽 트랜잭션에 붙지 않고 토스 호출 앞뒤로 따로 커밋한다
        this.requiresNew = new TransactionTemplate(transactionManager);
        this.requiresNew.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        // 0으로 먼저 등록해야 알림 규칙의 increase()가 첫 실패부터 잡는다
        for (String result : List.of("done", "retry", "failed")) {
            meterRegistry.counter(METRIC, "result", result);
        }
    }

    // 트랜잭션 밖에서 토스를 부르는 동안 쓸 값
    record Claimed(Long id, String paymentKey, String reason, long amount, long balanceAfter, int attempt) {
    }

    public void processNow(Long requestId) {
        List<Claimed> claimed = requiresNew.execute(status -> {
            LocalDateTime now = LocalDateTime.now(clock);
            return repository.findDueByIdForUpdate(requestId, now).map(request -> List.of(claim(request, now)))
                    .orElse(List.of());
        });
        claimed.forEach(this::attempt);
    }

    public int processDue() {
        List<Claimed> claimed = requiresNew.execute(status -> {
            LocalDateTime now = LocalDateTime.now(clock);
            return repository.findDueForUpdate(now, properties.cancel().batchSize()).stream()
                    .map(request -> claim(request, now))
                    .toList();
        });
        claimed.forEach(this::attempt);
        return claimed.size();
    }

    private Claimed claim(PgCancelRequest request, LocalDateTime now) {
        request.claim(now.plus(properties.cancel().lease()));
        return new Claimed(request.getId(), request.getPaymentKey(), request.getReason(), request.getAmount(),
                request.getBalanceAfter(), request.getAttempts() + 1);
    }

    private void attempt(Claimed claimed) {
        String error;
        try {
            // 앞 시도가 응답만 못 받고 성공했을 수 있다. 그대로 다시 보내면 두 번 환불된다
            if (claimed.attempt() > 1) {
                TossPayment current = tossPaymentsClient.getPayment(claimed.paymentKey());
                if (applied(current, claimed)) {
                    markDone(claimed);
                    return;
                }
            }
            TossPayment result = tossPaymentsClient.cancel(claimed.paymentKey(), claimed.reason(), claimed.amount(),
                    "cancel-" + claimed.id() + "-" + claimed.attempt());
            if (applied(result, claimed)) {
                markDone(claimed);
                return;
            }
            error = "예상하지 못한 취소 응답 status=" + result.status() + ", balance=" + result.balanceAmount();
        } catch (TossApiException e) {
            if (TossApiException.ALREADY_CANCELED_PAYMENT.equals(e.code())) {
                markDone(claimed);
                return;
            }
            error = "거절 status=" + e.httpStatus() + ", code=" + e.code();
        } catch (TossUnknownResultException e) {
            error = e.getMessage();
        }
        markFailed(claimed, error);
    }

    // 같은 결제의 요청은 앞 요청이 끝나야 다음을 처리하므로 잔액만 비교하면 된다
    private static boolean applied(TossPayment payment, Claimed claimed) {
        if (payment.balanceAmount() != null) {
            return payment.balanceAmount() <= claimed.balanceAfter();
        }
        return payment.isCanceled();
    }

    private void markDone(Claimed claimed) {
        requiresNew.executeWithoutResult(status -> repository.findById(claimed.id())
                .ifPresent(request -> request.markDone(LocalDateTime.now(clock))));
        meterRegistry.counter(METRIC, "result", "done").increment();
        log.info("PG 취소 완료 requestId={}, attempt={}", claimed.id(), claimed.attempt());
    }

    private void markFailed(Claimed claimed, String error) {
        TossPaymentsProperties.Cancel cancel = properties.cancel();
        boolean gaveUp = requiresNew.execute(status -> repository.findById(claimed.id()).map(request -> {
            LocalDateTime next = LocalDateTime.now(clock).plus(cancel.backoff(request.getAttempts() + 1));
            request.markFailedAttempt(error, next, cancel.maxAttempts());
            return request.getStatus() == PgCancelStatus.FAILED;
        }).orElse(false));
        if (gaveUp) {
            meterRegistry.counter(METRIC, "result", "failed").increment();
            log.error("PG 취소 최종 실패. 운영자 확인 필요 requestId={}, attempt={}, error={}",
                    claimed.id(), claimed.attempt(), error);
        } else {
            meterRegistry.counter(METRIC, "result", "retry").increment();
            log.warn("PG 취소 실패, 재시도 예정 requestId={}, attempt={}, error={}", claimed.id(), claimed.attempt(),
                    error);
        }
    }
}
