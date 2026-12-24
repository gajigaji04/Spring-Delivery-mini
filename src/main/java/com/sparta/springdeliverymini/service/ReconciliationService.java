package com.sparta.springdeliverymini.service;

import com.sparta.springdeliverymini.config.ReconciliationProperties;
import com.sparta.springdeliverymini.config.TossPaymentsProperties;
import com.sparta.springdeliverymini.entity.ReconciliationMismatch;
import com.sparta.springdeliverymini.entity.ReconciliationMismatchStatus;
import com.sparta.springdeliverymini.entity.ReconciliationMismatchType;
import com.sparta.springdeliverymini.entity.ReconciliationRun;
import com.sparta.springdeliverymini.entity.ReconciliationRunStatus;
import com.sparta.springdeliverymini.lock.DistributedLock;
import com.sparta.springdeliverymini.lock.LockUnavailableException;
import com.sparta.springdeliverymini.pg.FakeTossPaymentsClient;
import com.sparta.springdeliverymini.pg.TossApiException;
import com.sparta.springdeliverymini.pg.TossPayment;
import com.sparta.springdeliverymini.pg.TossPaymentsClient;
import com.sparta.springdeliverymini.pg.TossTransaction;
import com.sparta.springdeliverymini.pg.TossUnknownResultException;
import com.sparta.springdeliverymini.repository.ReconciliationMismatchRepository;
import com.sparta.springdeliverymini.repository.ReconciliationQueryRepository;
import com.sparta.springdeliverymini.repository.ReconciliationQueryRepository.InternalState;
import com.sparta.springdeliverymini.repository.ReconciliationRunRepository;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

// 토스 일 대사 (V33, docs/settlement-policy.md 11장) — 하루 동안 움직인 결제를 토스와 내부 기록에서 모두 찾아 1건씩 비교
//
// 순서
// 1. 토스 거래 목록 + 내부에서 그날 승인·취소된 결제 + 아직 열려 있는 불일치 → 확인할 결제 키
// 2. 목록과 내부 기록이 그대로 맞으면 일치
// 3. 아니면 토스 결제 조회(승인 금액·남은 금액)로 확정 → 불일치 기록. 목록만 보고 불일치로 단정하지 않음
//    (자정 전후의 시각 차이, 문서에 없는 취소 거래 표기 때문에 목록은 정상 결제도 달라 보일 수 있음)
//
// 지키는 것
// - 토스 응답을 하나라도 받지 못하면 FAILED로 끝내고 아무것도 판정하지 않음
// - 결제·정산 기록을 고치지 않음 — 찾아서 알리기만 함
// - 승인 복구(V32)·토스 취소가 진행 중인 결제는 판정을 미룸 → 다음 주기에 다시 대사
// - 토스 호출은 트랜잭션 밖, 결과 저장만 짧은 트랜잭션
// - 여러 번 실행해도 열린 불일치는 1건 (부분 UNIQUE 인덱스가 최종 근거, 분산 락은 중복 실행을 줄이는 용도)
@Slf4j
@Service
public class ReconciliationService {

    static final String LOCK_NAME = "toss-reconciliation";

    // 토스 문서의 시작·끝 시각 포함 여부가 불분명 → 앞뒤로 넉넉히 조회하고 거래 시각으로 직접 거름
    private static final Duration QUERY_MARGIN = Duration.ofMinutes(5);

    private final TossPaymentsClient tossPaymentsClient;
    private final ReconciliationQueryRepository queryRepository;
    private final ReconciliationRunRepository runRepository;
    private final ReconciliationMismatchRepository mismatchRepository;
    private final DistributedLock distributedLock;
    private final ReconciliationProperties properties;
    private final Clock clock;
    private final TransactionTemplate transaction;

    public ReconciliationService(TossPaymentsClient tossPaymentsClient, ReconciliationQueryRepository queryRepository,
                                 ReconciliationRunRepository runRepository,
                                 ReconciliationMismatchRepository mismatchRepository, DistributedLock distributedLock,
                                 ReconciliationProperties properties, Clock clock, MeterRegistry meterRegistry,
                                 PlatformTransactionManager transactionManager) {
        this.tossPaymentsClient = tossPaymentsClient;
        this.queryRepository = queryRepository;
        this.runRepository = runRepository;
        this.mismatchRepository = mismatchRepository;
        this.distributedLock = distributedLock;
        this.properties = properties;
        this.clock = clock;
        this.transaction = new TransactionTemplate(transactionManager);
        for (ReconciliationMismatchType type : ReconciliationMismatchType.values()) {
            Gauge.builder("reconciliation.mismatches.open", mismatchRepository,
                            r -> r.countByStatusAndType(ReconciliationMismatchStatus.OPEN, type))
                    .tag("type", type.name().toLowerCase())
                    .description("해결되지 않은 토스 대사 불일치 수")
                    .register(meterRegistry);
        }
        // 불일치 0건은 "문제 없음"과 "대사가 돌지 않음"을 구분하지 못하므로 따로 노출
        Gauge.builder("reconciliation.overdue.dates", this, ReconciliationService::countOverdueDates)
                .description("대사할 때가 됐는데 성공한 대사가 없는 날짜 수")
                .register(meterRegistry);
        // 처음 초과하기 전에도 0으로 노출 (scheduler.SettlementScheduler와 같은 이유)
        meterRegistry.counter(DistributedLock.OVERRUN_METRIC, "lock", LOCK_NAME);
    }

    // 주기 작업 — 최근 catch-up-days 중 끝나지 않은 날짜를 오래된 순으로 대사
    // 가짜 PG는 거래를 메모리에만 두어 재시작하면 모든 결제가 INTERNAL_ONLY로 보임 → 자동 실행은 실제 토스에서만
    public void reconcileDue() {
        if (!scheduled()) {
            return;
        }
        LocalDate lastClosed = properties.lastClosedDate(LocalDateTime.now(clock));
        for (int daysAgo = properties.catchUpDays() - 1; daysAgo >= 0; daysAgo--) {
            LocalDate date = lastClosed.minusDays(daysAgo);
            if (runRepository.existsByTargetDateAndStatusAndInProgressCount(date, ReconciliationRunStatus.COMPLETED, 0)) {
                continue;
            }
            try {
                reconcile(date);
            } catch (LockUnavailableException e) {
                log.error("토스 대사 건너뜀 — Redis 장애로 분산 락 확인 불가. 다음 주기에 다시 시도 date={}", date, e);
                return;
            }
        }
    }

    // 다른 인스턴스·요청이 대사 중이면 빈 값
    public Optional<ReconciliationRun> reconcile(LocalDate date) {
        ReconciliationRun[] result = new ReconciliationRun[1];
        distributedLock.executeIfAcquired(LOCK_NAME, properties.lockAtMostFor(), Duration.ZERO,
                () -> result[0] = run(date));
        return Optional.ofNullable(result[0]);
    }

    private double countOverdueDates() {
        if (!scheduled()) {
            return 0;
        }
        LocalDate lastClosed = properties.lastClosedDate(LocalDateTime.now(clock));
        int overdue = 0;
        for (int daysAgo = 0; daysAgo < properties.catchUpDays(); daysAgo++) {
            if (!runRepository.existsByTargetDateAndStatus(lastClosed.minusDays(daysAgo), ReconciliationRunStatus.COMPLETED)) {
                overdue++;
            }
        }
        return overdue;
    }

    private boolean scheduled() {
        return properties.enabled() && tossPaymentsClient.enabled()
                && tossPaymentsClient.mode() == TossPaymentsProperties.Mode.REAL;
    }

    private ReconciliationRun run(LocalDate date) {
        LocalDateTime startedAt = LocalDateTime.now(clock);
        ReconciliationRun run;
        try {
            run = compare(date, startedAt);
        } catch (RuntimeException e) {
            log.error("토스 대사 실패 — 판정하지 않음 date={}", date, e);
            return transaction.execute(status -> runRepository.save(
                    ReconciliationRun.failed(date, e.getClass().getSimpleName() + ": " + e.getMessage(), startedAt,
                            LocalDateTime.now(clock))));
        }
        if (run.getMismatchCount() > 0) {
            log.error("토스 대사 불일치 발견 date={}, checked={}, mismatched={}", date, run.getCheckedCount(),
                    run.getMismatchCount());
        } else {
            log.info("토스 대사 완료 date={}, checked={}, inProgress={}", date, run.getCheckedCount(),
                    run.getInProgressCount());
        }
        return run;
    }

    // 토스 거래 목록에서 본 결제 1건의 그날 움직임
    private record Movement(long approved, long canceled) {

        Movement plus(TossTransaction transaction) {
            return new Movement(approved + (transaction.isApproval() ? transaction.absoluteAmount() : 0),
                    canceled + (transaction.isCancel() ? transaction.absoluteAmount() : 0));
        }
    }

    // type == null이면 일치, inProgress면 판정 보류
    record Verdict(ReconciliationMismatchType type, boolean inProgress, Long orderId, Long internalAmount, Long pgAmount) {

        static final Verdict MATCHED = new Verdict(null, false, null, null, null);
        static final Verdict IN_PROGRESS = new Verdict(null, true, null, null, null);
    }

    private ReconciliationRun compare(LocalDate date, LocalDateTime startedAt) {
        LocalDateTime from = date.atStartOfDay();
        LocalDateTime to = date.plusDays(1).atStartOfDay();

        Map<String, Movement> pg = new LinkedHashMap<>();
        Map<String, String> pgOrderIds = new HashMap<>();
        int ignored = 0;
        for (TossTransaction transaction : fetchTransactions(from, to)) {
            if (!transaction.isApproval() && !transaction.isCancel()) {
                continue; // 거절·만료 등 돈이 움직이지 않은 거래
            }
            if (!PaymentService.isTossOrderId(transaction.orderId())) {
                ignored++; // 같은 토스 상점(테스트 키)을 쓰는 다른 서비스의 거래
                continue;
            }
            pg.merge(transaction.paymentKey(), new Movement(0, 0).plus(transaction), (a, b) -> a.plus(transaction));
            pgOrderIds.put(transaction.paymentKey(), transaction.orderId());
        }

        Set<String> openKeys = new HashSet<>();
        mismatchRepository.findAllByStatusOrderByIdAsc(ReconciliationMismatchStatus.OPEN)
                .forEach(m -> openKeys.add(m.getPaymentKey()));
        Set<String> internalKeys = new LinkedHashSet<>(queryRepository.findKeysMovedBetween(from, to));
        internalKeys.addAll(openKeys);
        internalKeys.removeIf(key -> !issuedByCurrentMode(key));
        Set<String> keys = new LinkedHashSet<>(pg.keySet());
        keys.addAll(internalKeys);

        Map<String, InternalState> internal = queryRepository.findStates(keys, from, to);
        Map<String, Verdict> verdicts = new LinkedHashMap<>();
        for (String key : keys) {
            InternalState state = internal.get(key);
            boolean matched = !openKeys.contains(key) && matchesList(state, pg.get(key), from, to);
            verdicts.put(key, matched ? Verdict.MATCHED : confirm(key, pgOrderIds.get(key), from, to));
        }

        long internalApproved = 0;
        long internalCanceled = 0;
        for (InternalState state : internal.values()) {
            internalApproved += state.hasPayment() && isWithin(state.approvedAt(), from, to) ? state.amount() : 0;
            internalCanceled += state.canceledInDay();
        }
        ReconciliationRun.Totals totals = new ReconciliationRun.Totals(internalApproved, internalCanceled,
                pg.values().stream().mapToLong(Movement::approved).sum(),
                pg.values().stream().mapToLong(Movement::canceled).sum());
        int ignoredCount = ignored;
        return transaction.execute(status -> save(date, verdicts, ignoredCount, totals, startedAt));
    }

    // 하루치 거래 전부 — 정렬 순서와 "마지막 페이지" 표시가 문서에 없으므로 순서를 가정하지 않고,
    // 요청한 건수보다 적게 오면 끝으로 봄. 새 거래가 없는 페이지가 반복되거나 한도를 넘으면 실패(일부만 비교하지 않음)
    private List<TossTransaction> fetchTransactions(LocalDateTime from, LocalDateTime to) {
        Map<String, TossTransaction> all = new LinkedHashMap<>();
        String startingAfter = null;
        for (int page = 0; page < properties.maxPages(); page++) {
            List<TossTransaction> transactions = tossPaymentsClient.getTransactions(from.minus(QUERY_MARGIN),
                    to.plus(QUERY_MARGIN), startingAfter, properties.pageSize(), properties.queryTimeout());
            int before = all.size();
            for (TossTransaction transaction : transactions) {
                if (transaction.transactionKey() == null || transaction.paymentKey() == null) {
                    throw new TossUnknownResultException("토스페이먼츠 거래에 식별 키가 없음");
                }
                all.put(transaction.transactionKey(), transaction);
            }
            if (transactions.size() < properties.pageSize()) {
                List<TossTransaction> result = new ArrayList<>(all.values());
                result.removeIf(t -> !isWithin(t.transactionAtIn(clock.getZone()), from, to));
                return result;
            }
            if (all.size() == before) {
                throw new TossUnknownResultException("토스페이먼츠 거래 조회가 다음 페이지로 넘어가지 않음");
            }
            startingAfter = transactions.getLast().transactionKey();
        }
        throw new TossUnknownResultException("하루 거래가 조회 한도(page-size × max-pages)를 넘음");
    }

    // 목록만으로 일치로 볼 수 있는 경우 — 그날 승인되고, 취소까지 양쪽이 똑같고, 내부 장부와 취소 기록도 서로 맞을 때만
    private static boolean matchesList(InternalState state, Movement pg, LocalDateTime from, LocalDateTime to) {
        return state != null && pg != null && state.hasPayment() && isWithin(state.approvedAt(), from, to)
                && !state.inProgress() && !state.cancelFailed()
                && pg.approved() == state.amount()
                && pg.canceled() == state.canceledInDay()
                && state.remaining() == state.amount() - state.canceledTotal();
    }

    // 토스 결제 조회로 확정. 조회하는 사이 환불 등으로 내부가 바뀌면 서로 다른 시점을 비교하게 되므로 판정을 미룸
    private Verdict confirm(String key, String pgOrderId, LocalDateTime from, LocalDateTime to) {
        InternalState before = queryRepository.findStates(List.of(key), from, to).get(key);
        if (before != null && before.inProgress()) {
            return Verdict.IN_PROGRESS;
        }
        TossPayment payment;
        try {
            payment = tossPaymentsClient.getPayment(key);
        } catch (TossApiException e) {
            if (e.httpStatus() != 404) {
                throw e; // 키 오류·호출 한도 등은 "토스에 결제가 없다"는 뜻이 아님 → 대사 실패
            }
            payment = null;
        }
        InternalState after = queryRepository.findStates(List.of(key), from, to).get(key);
        if (before == null ? after != null : !before.equals(after)) {
            return Verdict.IN_PROGRESS;
        }
        return judge(after, payment, pgOrderId);
    }

    static Verdict judge(InternalState state, TossPayment payment, String pgOrderId) {
        boolean approved = payment != null && payment.wasApproved();
        long balance = approved ? payment.remainingAmount() : 0;
        Long orderId = state != null && state.orderId() != null ? state.orderId() : PaymentService.orderIdOf(pgOrderId);
        if (state == null || !state.hasPayment()) {
            // 결제 기록이 없으면 토스에 남은 돈도 없어야 함 (보상 취소가 끝난 승인은 잔액 0이라 일치)
            return balance == 0 ? Verdict.MATCHED
                    : new Verdict(ReconciliationMismatchType.PG_ONLY, false, orderId, null, balance);
        }
        if (!approved) {
            return new Verdict(ReconciliationMismatchType.INTERNAL_ONLY, false, orderId, state.amount(), null);
        }
        if (payment.totalAmount() == null || !payment.totalAmount().equals(state.amount())) {
            return new Verdict(ReconciliationMismatchType.AMOUNT_MISMATCH, false, orderId, state.amount(),
                    payment.totalAmount());
        }
        if (balance != state.remaining()) {
            return new Verdict(ReconciliationMismatchType.BALANCE_MISMATCH, false, orderId, state.remaining(), balance);
        }
        return Verdict.MATCHED;
    }

    private ReconciliationRun save(LocalDate date, Map<String, Verdict> verdicts, int ignored,
                                   ReconciliationRun.Totals totals, LocalDateTime startedAt) {
        LocalDateTime now = LocalDateTime.now(clock);
        int inProgress = (int) verdicts.values().stream().filter(Verdict::inProgress).count();
        int mismatched = (int) verdicts.values().stream().filter(v -> v.type() != null).count();
        ReconciliationRun run = runRepository.save(ReconciliationRun.completed(date, verdicts.size(), inProgress,
                mismatched, ignored, totals, startedAt, now));

        Map<String, List<ReconciliationMismatch>> open = new HashMap<>();
        mismatchRepository.findAllByStatusOrderByIdAsc(ReconciliationMismatchStatus.OPEN)
                .forEach(m -> open.computeIfAbsent(m.getPaymentKey(), k -> new ArrayList<>()).add(m));
        verdicts.forEach((key, verdict) -> {
            if (verdict.inProgress()) {
                return;
            }
            boolean known = false;
            for (ReconciliationMismatch mismatch : open.getOrDefault(key, List.of())) {
                if (mismatch.getType() == verdict.type()) {
                    mismatch.seenAgain(run, verdict.internalAmount(), verdict.pgAmount());
                    known = true;
                } else {
                    mismatch.resolve(run, now); // 일치하게 됐거나 다른 종류의 불일치로 바뀜
                }
            }
            if (verdict.type() != null && !known) {
                mismatchRepository.save(new ReconciliationMismatch(run, verdict.type(), key, verdict.orderId(),
                        verdict.internalAmount(), verdict.pgAmount()));
            }
        });
        return run;
    }

    // 가짜 PG와 실제 토스를 오가며 쓴 DB에서, 지금 모드가 모르는 결제를 "토스에 없음"으로 판정하지 않도록
    private boolean issuedByCurrentMode(String paymentKey) {
        return paymentKey.startsWith(FakeTossPaymentsClient.PAYMENT_KEY_PREFIX)
                == (tossPaymentsClient.mode() == TossPaymentsProperties.Mode.FAKE);
    }

    private static boolean isWithin(LocalDateTime time, LocalDateTime from, LocalDateTime to) {
        return time != null && !time.isBefore(from) && time.isBefore(to);
    }
}
