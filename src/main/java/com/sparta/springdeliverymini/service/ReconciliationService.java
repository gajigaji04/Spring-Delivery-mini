package com.sparta.springdeliverymini.service;

import com.sparta.springdeliverymini.config.ReconciliationProperties;
import com.sparta.springdeliverymini.config.TossPaymentsProperties;
import com.sparta.springdeliverymini.entity.ReconciliationKind;
import com.sparta.springdeliverymini.entity.ReconciliationMismatch.Finding;
import com.sparta.springdeliverymini.entity.ReconciliationMismatchType;
import com.sparta.springdeliverymini.entity.ReconciliationRun;
import com.sparta.springdeliverymini.lock.DistributedLock;
import com.sparta.springdeliverymini.lock.LockUnavailableException;
import com.sparta.springdeliverymini.pg.FakeTossPaymentsClient;
import com.sparta.springdeliverymini.pg.TossApiException;
import com.sparta.springdeliverymini.pg.TossOrderId;
import com.sparta.springdeliverymini.pg.TossPayment;
import com.sparta.springdeliverymini.pg.TossPaymentsClient;
import com.sparta.springdeliverymini.pg.TossTransaction;
import com.sparta.springdeliverymini.pg.TossUnknownResultException;
import com.sparta.springdeliverymini.repository.ReconciliationQueryRepository;
import com.sparta.springdeliverymini.repository.ReconciliationQueryRepository.InternalState;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

// 하루 동안 움직인 결제를 토스와 내부 기록 양쪽에서 찾아 1건씩 비교한다. 불일치는 기록만 하고 고치지 않는다.
//
// 거래 목록은 찾는 데만 쓰고, 목록과 다르면 결제를 조회해 확정한다. 자정 전후 시각 차이 등으로 정상 결제도 달라 보일 수 있다.
// 토스 응답을 하나라도 못 받으면 아무것도 판정하지 않고, 복구나 취소가 진행 중인 결제는 다음 주기로 미룬다.
@Slf4j
@Service
public class ReconciliationService {

    static final String LOCK_NAME = "toss-reconciliation";

    private static final ReconciliationKind KIND = ReconciliationKind.TOSS;

    // 시작과 끝 시각이 포함되는지 토스 문서에 없어 넉넉히 조회하고 직접 거른다
    private static final Duration QUERY_MARGIN = Duration.ofMinutes(5);

    private final TossPaymentsClient tossPaymentsClient;
    private final ReconciliationQueryRepository queryRepository;
    private final ReconciliationRecorder recorder;
    private final DistributedLock distributedLock;
    private final ReconciliationProperties properties;
    private final Clock clock;

    public ReconciliationService(TossPaymentsClient tossPaymentsClient, ReconciliationQueryRepository queryRepository,
                                 ReconciliationRecorder recorder, DistributedLock distributedLock,
                                 ReconciliationProperties properties, Clock clock, MeterRegistry meterRegistry) {
        this.tossPaymentsClient = tossPaymentsClient;
        this.queryRepository = queryRepository;
        this.recorder = recorder;
        this.distributedLock = distributedLock;
        this.properties = properties;
        this.clock = clock;
        // 불일치 0건만으로는 대사가 안 돈 것인지 알 수 없다
        Gauge.builder("reconciliation.overdue.dates", this, s -> !s.scheduled() ? 0
                        : recorder.countOverdueDates(KIND, s.lastClosedDate(), s.properties.catchUpDays()))
                .tag("kind", "toss")
                .description("대사할 때가 됐는데 성공한 대사가 없는 날짜 수")
                .register(meterRegistry);
        meterRegistry.counter(DistributedLock.OVERRUN_METRIC, "lock", LOCK_NAME);
    }

    // 가짜 PG는 재시작하면 거래가 사라져 모든 결제가 불일치로 보이므로 자동 실행하지 않는다
    public void reconcileDue() {
        if (!scheduled()) {
            return;
        }
        for (LocalDate date : recorder.pendingDates(KIND, lastClosedDate(), properties.catchUpDays())) {
            try {
                reconcile(date);
            } catch (LockUnavailableException e) {
                log.error("토스 대사 건너뜀. Redis 장애로 분산 락 확인 불가. 다음 주기에 다시 시도 date={}", date, e);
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

    private LocalDate lastClosedDate() {
        return properties.lastClosedDate(LocalDateTime.now(clock));
    }

    private boolean scheduled() {
        return properties.enabled() && tossPaymentsClient.enabled()
                && tossPaymentsClient.mode() == TossPaymentsProperties.Mode.REAL;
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

    // 토스 거래 목록에서 본 결제 1건의 하루 승인액과 취소액
    private record Movement(long approved, long canceled) {
        Movement plus(TossTransaction transaction) {
            return new Movement(approved + (transaction.isApproval() ? transaction.absoluteAmount() : 0),
                    canceled + (transaction.isCancel() ? transaction.absoluteAmount() : 0));
        }
    }

    // type이 null이면 일치. inProgress면 판정을 미룬다
    record Verdict(ReconciliationMismatchType type, boolean inProgress, Long orderId, Long internalAmount, Long pgAmount) {
        static final Verdict MATCHED = new Verdict(null, false, null, null, null);
        static final Verdict IN_PROGRESS = new Verdict(null, true, null, null, null);
    }

    private ReconciliationRecorder.Result compare(LocalDate date) {
        LocalDateTime from = date.atStartOfDay();
        LocalDateTime to = date.plusDays(1).atStartOfDay();

        Map<String, Movement> pg = new LinkedHashMap<>();
        Map<String, String> pgOrderIds = new HashMap<>();
        int ignored = 0;
        for (TossTransaction transaction : fetchTransactions(from, to)) {
            if (!transaction.isApproval() && !transaction.isCancel()) {
                continue; // 거절·만료 등 돈이 움직이지 않은 거래
            }
            if (!TossOrderId.isIssuedByUs(transaction.orderId())) {
                ignored++; // 같은 토스 상점(테스트 키)을 쓰는 다른 서비스의 거래
                continue;
            }
            pg.merge(transaction.paymentKey(), new Movement(0, 0).plus(transaction), (a, b) -> a.plus(transaction));
            pgOrderIds.put(transaction.paymentKey(), transaction.orderId());
        }

        Set<String> openKeys = recorder.openKeys(KIND);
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

        int inProgress = (int) verdicts.values().stream().filter(Verdict::inProgress).count();
        Map<String, List<Finding>> judged = new LinkedHashMap<>();
        verdicts.forEach((key, verdict) -> {
            if (!verdict.inProgress()) {
                judged.put(key, verdict.type() == null ? List.of() : List.of(new Finding(verdict.type(), key,
                        verdict.orderId(), null, null, verdict.internalAmount(), verdict.pgAmount(), null)));
            }
        });
        return new ReconciliationRecorder.Result(verdicts.size(), inProgress, ignored,
                totals(internal.values(), pg.values(), from, to), judged);
    }

    private static ReconciliationRun.Totals totals(Collection<InternalState> internal, Collection<Movement> pg,
                                                   LocalDateTime from, LocalDateTime to) {
        long approved = internal.stream()
                .filter(state -> state.hasPayment() && isWithin(state.approvedAt(), from, to))
                .mapToLong(InternalState::amount).sum();
        long canceled = internal.stream().mapToLong(InternalState::canceledInDay).sum();
        return new ReconciliationRun.Totals(approved, canceled,
                pg.stream().mapToLong(Movement::approved).sum(),
                pg.stream().mapToLong(Movement::canceled).sum());
    }

    // 정렬 순서와 마지막 페이지 표시가 토스 문서에 없어, 요청한 건수보다 적게 오면 끝으로 본다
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

    // 조회 없이 목록만으로 일치라고 볼 수 있는 경우
    private static boolean matchesList(InternalState state, Movement pg, LocalDateTime from, LocalDateTime to) {
        return state != null && pg != null && state.hasPayment() && isWithin(state.approvedAt(), from, to)
                && !state.inProgress() && !state.cancelFailed()
                && pg.approved() == state.amount()
                && pg.canceled() == state.canceledInDay()
                && state.remaining() == state.amount() - state.canceledTotal();
    }

    // 토스를 조회하는 사이 환불 등으로 내부 기록이 바뀌면 판정을 미룬다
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
                throw e;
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
        Long orderId = state != null && state.orderId() != null ? state.orderId() : TossOrderId.orderIdOf(pgOrderId);
        if (state == null || !state.hasPayment()) {
            // 보상 취소가 끝난 승인은 잔액이 0이라 일치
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

    // 가짜 PG와 실제 토스를 오가며 쓴 DB에서는 지금 모드의 결제만 비교한다
    private boolean issuedByCurrentMode(String paymentKey) {
        return paymentKey.startsWith(FakeTossPaymentsClient.PAYMENT_KEY_PREFIX)
                == (tossPaymentsClient.mode() == TossPaymentsProperties.Mode.FAKE);
    }

    private static boolean isWithin(LocalDateTime time, LocalDateTime from, LocalDateTime to) {
        return time != null && !time.isBefore(from) && time.isBefore(to);
    }
}
