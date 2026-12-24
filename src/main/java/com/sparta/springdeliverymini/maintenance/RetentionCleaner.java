package com.sparta.springdeliverymini.maintenance;

import com.sparta.springdeliverymini.config.RetentionProperties;
import com.sparta.springdeliverymini.repository.ConsumedEventRepository;
import com.sparta.springdeliverymini.repository.OutboxEventRepository;
import com.sparta.springdeliverymini.repository.PaymentIdempotencyKeyRepository;
import com.sparta.springdeliverymini.repository.RefreshTokenRepository;
import io.micrometer.core.instrument.MeterRegistry;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.function.IntUnaryOperator;

// 보관 기간이 지난 보조 기록을 지운다. 결제, 정산, 알림 기록은 지우지 않는다.
// 한 번에 모두 지우면 트랜잭션이 길어지므로 batch-size건씩 나누고, 한 테이블이 실패해도 나머지는 계속한다.
// SKIP LOCKED로 잡아 여러 서버가 함께 돌아도 서로 기다리지 않는다.
@Slf4j
@Component
@RequiredArgsConstructor
public class RetentionCleaner {

    private final OutboxEventRepository outboxEventRepository;
    private final ConsumedEventRepository consumedEventRepository;
    private final PaymentIdempotencyKeyRepository idempotencyKeyRepository;
    private final RefreshTokenRepository refreshTokenRepository;
    private final RetentionProperties properties;
    private final Clock clock;
    private final MeterRegistry meterRegistry;

    public CleanupResult cleanUp() {
        LocalDateTime now = LocalDateTime.now(clock);
        LocalDateTime outboxBefore = now.minus(properties.outboxPublished());
        LocalDateTime consumedBefore = now.minus(properties.consumedEvents());
        LocalDateTime keysBefore = now.minus(properties.paymentIdempotencyKeys());
        LocalDateTime refreshTokensBefore = now.minus(properties.refreshTokens());

        long outbox = deleteInBatches("outbox_events",
                limit -> outboxEventRepository.deletePublishedBefore(outboxBefore, limit));
        long consumed = deleteInBatches("consumed_events",
                limit -> consumedEventRepository.deleteConsumedBefore(consumedBefore, limit));
        long keys = deleteInBatches("payment_idempotency_keys",
                limit -> idempotencyKeyRepository.deleteCreatedBefore(keysBefore, limit));
        long refreshTokens = deleteInBatches("refresh_tokens",
                limit -> refreshTokenRepository.deleteExpiredBefore(refreshTokensBefore, limit));
        return new CleanupResult(outbox, consumed, keys, refreshTokens);
    }

    // max-batches-per-run에 닿으면 나머지는 다음 주기에 지운다
    private long deleteInBatches(String table, IntUnaryOperator deleteBatch) {
        long total = 0;
        try {
            for (int i = 0; i < properties.maxBatchesPerRun(); i++) {
                int deleted = deleteBatch.applyAsInt(properties.batchSize());
                total += deleted;
                if (deleted < properties.batchSize()) {
                    break;
                }
            }
        } catch (RuntimeException e) {
            log.error("보관 기간 정리 실패 — 다음 주기에 다시 시도 table={}, deletedSoFar={}", table, total, e);
        }
        if (total > 0) {
            meterRegistry.counter("retention.deleted", "table", table).increment(total);
            log.info("보관 기간 정리 table={}, deleted={}", table, total);
        }
        return total;
    }

    public record CleanupResult(long outboxEvents, long consumedEvents, long paymentIdempotencyKeys,
                                long refreshTokens) {
    }
}
