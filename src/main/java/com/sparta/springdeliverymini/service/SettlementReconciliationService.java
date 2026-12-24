package com.sparta.springdeliverymini.service;

import com.sparta.springdeliverymini.config.SettlementReconciliationProperties;
import com.sparta.springdeliverymini.entity.ReconciliationKind;
import com.sparta.springdeliverymini.entity.ReconciliationMismatch.Finding;
import com.sparta.springdeliverymini.entity.ReconciliationMismatchType;
import com.sparta.springdeliverymini.entity.ReconciliationRun;
import com.sparta.springdeliverymini.lock.DistributedLock;
import com.sparta.springdeliverymini.lock.LockUnavailableException;
import com.sparta.springdeliverymini.repository.SettlementLedgerRepository;
import com.sparta.springdeliverymini.repository.SettlementLedgerRepository.StoreDay;
import com.sparta.springdeliverymini.repository.SettlementLedgerRepository.Sum;
import com.sparta.springdeliverymini.repository.SettlementLedgerRepository.UndeductedRefund;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeSet;

// 정산 대사 (V34, docs/settlement-policy.md 12장) — 결제·환불 원장으로 다시 계산한 금액과 정산 기록을 매장별로 비교
// - 토스 대사(ReconciliationService)가 "결제 기록이 맞는지"를, 이 대사는 "그 결제가 빠짐없이 정산됐는지"를 확인
// - 정산 기록은 바꾸지 않음(불변) — 찾아서 알리기만 함
// - 열린 불일치가 있는 날짜는 함께 다시 확인 → 재집계로 해결되면 다음 대사에서 RESOLVED
@Slf4j
@Service
public class SettlementReconciliationService {

    static final String LOCK_NAME = "settlement-reconciliation";

    private static final ReconciliationKind KIND = ReconciliationKind.SETTLEMENT;

    private final SettlementLedgerRepository ledgerRepository;
    private final ReconciliationRecorder recorder;
    private final DistributedLock distributedLock;
    private final SettlementReconciliationProperties properties;
    private final Clock clock;

    public SettlementReconciliationService(SettlementLedgerRepository ledgerRepository, ReconciliationRecorder recorder,
                                           DistributedLock distributedLock, SettlementReconciliationProperties properties,
                                           Clock clock, MeterRegistry meterRegistry) {
        this.ledgerRepository = ledgerRepository;
        this.recorder = recorder;
        this.distributedLock = distributedLock;
        this.properties = properties;
        this.clock = clock;
        Gauge.builder("reconciliation.overdue.dates", this, s -> !s.properties.enabled() ? 0
                        : recorder.countOverdueDates(KIND, s.lastClosedDate(), s.properties.catchUpDays()))
                .tag("kind", "settlement")
                .description("대사할 때가 됐는데 성공한 대사가 없는 날짜 수")
                .register(meterRegistry);
        meterRegistry.counter(DistributedLock.OVERRUN_METRIC, "lock", LOCK_NAME);
    }

    public LocalDate lastClosedDate() {
        return properties.lastClosedDate(LocalDateTime.now(clock));
    }

    // 주기 작업
    public void reconcileDue() {
        for (LocalDate date : recorder.pendingDates(KIND, lastClosedDate(), properties.catchUpDays())) {
            try {
                reconcile(date);
            } catch (LockUnavailableException e) {
                log.error("정산 대사 건너뜀 — Redis 장애로 분산 락 확인 불가. 다음 주기에 다시 시도 date={}", date, e);
                return;
            }
        }
    }

    // 다른 인스턴스·요청이 대사 중이면 빈 값
    public Optional<ReconciliationRun> reconcile(LocalDate date) {
        if (date.isAfter(lastClosedDate())) {
            throw new IllegalArgumentException("아직 정산 대사를 할 수 없는 날짜입니다: " + date);
        }
        ReconciliationRun[] result = new ReconciliationRun[1];
        distributedLock.executeIfAcquired(LOCK_NAME, properties.lockAtMostFor(), Duration.ZERO, () -> result[0] = run(date));
        return Optional.ofNullable(result[0]);
    }

    private ReconciliationRun run(LocalDate date) {
        LocalDateTime startedAt = LocalDateTime.now(clock);
        ReconciliationRecorder.Result result;
        try {
            result = compare(date);
        } catch (RuntimeException e) {
            return recorder.fail(KIND, date, startedAt, e);
        }
        return recorder.complete(KIND, date, startedAt, result);
    }

    private ReconciliationRecorder.Result compare(LocalDate date) {
        Map<String, List<Finding>> judged = new LinkedHashMap<>();
        TreeSet<LocalDate> dates = new TreeSet<>(List.of(date));
        for (String key : recorder.openKeys(KIND)) {
            judged.put(key, new ArrayList<>()); // 아래에서 다시 발견되지 않으면 해결된 것
            dates.add(LocalDate.parse(key.substring(key.indexOf(':') + 1)));
        }

        List<StoreDay> target = List.of();
        for (LocalDate each : dates) {
            List<StoreDay> days = ledgerRepository.findStoreDays(each);
            days.forEach(day -> judge(day, each).forEach(f -> add(judged, f)));
            if (each.equals(date)) {
                target = days;
            }
        }
        // 대사 날짜가 아니라 마지막 마감일 기준 — 지난 날짜를 대사해도 최근의 미차감 환불이 "해결"로 바뀌지 않도록
        for (UndeductedRefund refund : ledgerRepository.findRefundsNotDeductedBefore(lastClosedDate())) {
            add(judged, finding(ReconciliationMismatchType.REFUND_NOT_DEDUCTED, refund.storeId(), refund.refundDate(),
                    refund.settlementAmount(), null, "차감되지 않은 환불 " + refund.count() + "건"));
        }

        return new ReconciliationRecorder.Result(target.size(), 0, 0, new ReconciliationRun.Totals(
                target.stream().mapToLong(d -> d.ledgerSales().amount()).sum(),
                target.stream().mapToLong(d -> d.ledgerRefunds().amount()).sum(),
                target.stream().mapToLong(d -> d.recordedSales().amount()).sum(),
                target.stream().mapToLong(d -> d.recordedRefunds().amount()).sum()), judged);
    }

    private static List<Finding> judge(StoreDay day, LocalDate date) {
        if (!day.settled()) {
            return List.of(finding(ReconciliationMismatchType.SETTLEMENT_MISSING, day.storeId(), date,
                    day.ledgerSales().settlement(), null, "판매 " + day.ledgerSales().count() + "건"));
        }
        List<Finding> findings = new ArrayList<>();
        if (!day.ledgerSales().equals(day.recordedSales())) {
            findings.add(finding(ReconciliationMismatchType.SALES_MISMATCH, day.storeId(), date,
                    day.ledgerSales().settlement(), day.recordedSales().settlement(),
                    describe("판매", day.ledgerSales(), day.recordedSales())));
        }
        if (!day.ledgerRefunds().equals(day.recordedRefunds())) {
            findings.add(finding(ReconciliationMismatchType.REFUND_MISMATCH, day.storeId(), date,
                    day.ledgerRefunds().settlement(), day.recordedRefunds().settlement(),
                    describe("환불", day.ledgerRefunds(), day.recordedRefunds())));
        }
        if (day.ledgerCarriedIn() != day.recordedCarriedIn()) {
            findings.add(finding(ReconciliationMismatchType.CARRYOVER_MISMATCH, day.storeId(), date,
                    day.ledgerCarriedIn(), day.recordedCarriedIn(), null));
        }
        return findings;
    }

    // 건수·금액·수수료 중 무엇이 다른지 — 정산액만 보여 주면 정산액은 같고 수수료만 다른 경우를 알 수 없음
    private static String describe(String name, Sum ledger, Sum recorded) {
        return "%s 원장 %d건 %,d원(수수료 %,d원) / 정산 %d건 %,d원(수수료 %,d원)".formatted(name, ledger.count(),
                ledger.amount(), ledger.fee(), recorded.count(), recorded.amount(), recorded.fee());
    }

    private static Finding finding(ReconciliationMismatchType type, long storeId, LocalDate date, Long internalAmount,
                                   Long comparedAmount, String detail) {
        return new Finding(type, storeId + ":" + date, null, storeId, date, internalAmount, comparedAmount, detail);
    }

    private static void add(Map<String, List<Finding>> judged, Finding finding) {
        judged.computeIfAbsent(finding.referenceKey(), k -> new ArrayList<>()).add(finding);
    }
}
