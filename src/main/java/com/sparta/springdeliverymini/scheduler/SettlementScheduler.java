package com.sparta.springdeliverymini.scheduler;

import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import lombok.extern.slf4j.Slf4j;
import com.sparta.springdeliverymini.config.TimeConfig;
import com.sparta.springdeliverymini.entity.SettlementPeriod;
import com.sparta.springdeliverymini.lock.DistributedLock;
import com.sparta.springdeliverymini.lock.LockUnavailableException;
import com.sparta.springdeliverymini.logging.TraceIdFilter;
import com.sparta.springdeliverymini.service.SettlementAggregationService;
import com.sparta.springdeliverymini.service.SettlementAggregationService.DailyResult;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.concurrent.atomic.AtomicLong;

// 매일 01:10에 일 정산을 집계한다. 전날 정산은 01:00부터 집계할 수 있어 10분 여유를 뒀다.
//
// - 실행을 놓친 날을 채우도록 최근 catch-up-days일을 함께 집계한다. 이미 정산이 있으면 건너뛴다. 더 오래된 날은 관리자가 재집계한다.
// - 분산 락은 여러 서버가 같은 일을 하지 않게 할 뿐이고, 중복 정산은 DB UNIQUE가 막는다.
// - 실행 시간과 락 TTL을 메트릭으로 남겨 TTL이 충분한지 확인한다.
@Slf4j
@Component
public class SettlementScheduler {

    static final String LOCK_NAME = "settlement-daily-aggregation";

    private final SettlementAggregationService settlementAggregationService;
    private final Clock clock;
    private final DistributedLock distributedLock;
    private final int catchUpDays;
    private final Duration lockAtMostFor;
    private final Duration lockAtLeastFor;
    private final MeterRegistry meterRegistry;
    // 하루 한 번 실행이라 Timer의 최댓값은 몇 분 뒤 사라진다. 그래서 마지막 값을 따로 둔다
    private final AtomicLong lastDurationMillis = new AtomicLong();

    public SettlementScheduler(SettlementAggregationService settlementAggregationService,
                               Clock clock,
                               DistributedLock distributedLock,
                               MeterRegistry meterRegistry,
                               @Value("${settlement.scheduler.catch-up-days:7}") int catchUpDays,
                               @Value("${settlement.scheduler.lock-at-most-for:30m}") Duration lockAtMostFor,
                               @Value("${settlement.scheduler.lock-at-least-for:5m}") Duration lockAtLeastFor) {
        if (catchUpDays < 1) {
            throw new IllegalArgumentException("settlement.scheduler.catch-up-days는 1 이상이어야 합니다: " + catchUpDays);
        }
        // 설정 실수가 새벽 실행 때가 아니라 기동할 때 드러나게 한다
        if (lockAtMostFor.isNegative() || lockAtMostFor.isZero()
                || lockAtLeastFor.isNegative() || lockAtLeastFor.compareTo(lockAtMostFor) > 0) {
            throw new IllegalArgumentException("settlement.scheduler.lock-at-least-for는 0 이상, lock-at-most-for(0 초과) 이하여야 합니다: "
                    + lockAtLeastFor + " / " + lockAtMostFor);
        }
        this.settlementAggregationService = settlementAggregationService;
        this.clock = clock;
        this.distributedLock = distributedLock;
        this.catchUpDays = catchUpDays;
        this.lockAtMostFor = lockAtMostFor;
        this.lockAtLeastFor = lockAtLeastFor;
        this.meterRegistry = meterRegistry;
        Gauge.builder("settlement.scheduler.last.duration.seconds", lastDurationMillis, v -> v.get() / 1000.0)
                .description("마지막 일 정산 자동 집계 소요 시간 (실행 전에는 0)")
                .register(meterRegistry);
        Gauge.builder("settlement.scheduler.lock.at.most.seconds", lockAtMostFor, Duration::toSeconds)
                .description("일 정산 스케줄러 분산 락 최대 유지 시간 (settlement.scheduler.lock-at-most-for)")
                .register(meterRegistry);
        // 0으로 먼저 등록해야 알림 규칙의 increase()가 첫 번째부터 잡는다
        for (String result : new String[]{"executed", "skipped_locked", "skipped_redis_unavailable"}) {
            meterRegistry.counter("settlement.scheduler.runs", "result", result);
        }
        meterRegistry.counter(DistributedLock.OVERRUN_METRIC, "lock", LOCK_NAME);
    }

    private void countRun(String result) {
        meterRegistry.counter("settlement.scheduler.runs", "result", result).increment();
    }

    @Scheduled(cron = "${settlement.scheduler.cron:0 10 1 * * *}", zone = TimeConfig.ZONE_ID)
    public void aggregateDailySettlements() {
        // HTTP 요청이 없어 TraceIdFilter를 거치지 않으므로 실행마다 traceId를 만들어 로그를 묶는다
        String previous = MDC.get(TraceIdFilter.MDC_KEY);
        MDC.put(TraceIdFilter.MDC_KEY, TraceIdFilter.newTraceId());
        try {
            boolean executed = distributedLock.executeIfAcquired(
                    LOCK_NAME, lockAtMostFor, lockAtLeastFor, this::aggregateRecentDays);
            countRun(executed ? "executed" : "skipped_locked");
            if (!executed) {
                log.info("일 정산 자동 집계 건너뜀 — 다른 인스턴스가 실행 중이거나 방금 실행함 lock={}", LOCK_NAME);
            }
        } catch (LockUnavailableException e) {
            countRun("skipped_redis_unavailable");
            // 락 없이 실행하면 모든 서버가 함께 집계할 수 있다
            log.error("일 정산 자동 집계 건너뜀 — Redis 장애로 분산 락 확인 불가. 다음 실행에서 최근 {}일을 다시 집계함", catchUpDays, e);
        } finally {
            // 스레드를 재사용하므로 traceId를 지운다
            if (previous == null) {
                MDC.remove(TraceIdFilter.MDC_KEY);
            } else {
                MDC.put(TraceIdFilter.MDC_KEY, previous);
            }
        }
    }

    private void aggregateRecentDays() {
        LocalDate lastClosed = SettlementPeriod.lastConfirmedDate(LocalDateTime.now(clock));
        log.info("일 정산 자동 집계 시작 lastClosed={}, catchUpDays={}", lastClosed, catchUpDays);
        // 시스템 시계가 바뀌어도 영향받지 않도록 nanoTime으로 잰다
        long startedAt = System.nanoTime();

        for (int daysAgo = catchUpDays - 1; daysAgo >= 0; daysAgo--) {
            LocalDate date = lastClosed.minusDays(daysAgo);
            try {
                DailyResult result = settlementAggregationService.aggregateDaily(date);
                log.info("일 정산 집계 date={}, created={}, skipped={}, failed={}",
                        result.date(), result.created(), result.skipped(), result.failed());
            } catch (RuntimeException e) {
                // 한 날짜의 오류가 다른 날짜의 집계를 막지 않게 한다
                log.error("일 정산 집계 실패 date={}", date, e);
            }
        }

        long elapsedMillis = Duration.ofNanos(System.nanoTime() - startedAt).toMillis();
        lastDurationMillis.set(elapsedMillis);
        log.info("일 정산 자동 집계 종료 elapsedMs={}, lockAtMostFor={}", elapsedMillis, lockAtMostFor);
    }
}
