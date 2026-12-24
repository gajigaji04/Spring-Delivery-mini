package com.sparta.springdeliverymini.service;

import com.sparta.springdeliverymini.config.ReconciliationProperties;
import com.sparta.springdeliverymini.config.TossPaymentsProperties;
import com.sparta.springdeliverymini.entity.ReconciliationKind;
import com.sparta.springdeliverymini.entity.ReconciliationMismatchType;
import com.sparta.springdeliverymini.entity.ReconciliationRun;
import com.sparta.springdeliverymini.entity.ReconciliationRunStatus;
import com.sparta.springdeliverymini.lock.DistributedLock;
import com.sparta.springdeliverymini.pg.TossApiException;
import com.sparta.springdeliverymini.pg.TossPayment;
import com.sparta.springdeliverymini.pg.TossPaymentsClient;
import com.sparta.springdeliverymini.pg.TossTransaction;
import com.sparta.springdeliverymini.pg.TossUnknownResultException;
import com.sparta.springdeliverymini.repository.ReconciliationMismatchRepository;
import com.sparta.springdeliverymini.repository.ReconciliationQueryRepository;
import com.sparta.springdeliverymini.repository.ReconciliationQueryRepository.InternalState;
import com.sparta.springdeliverymini.repository.ReconciliationRunRepository;
import com.sparta.springdeliverymini.service.ReconciliationService.Verdict;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.transaction.PlatformTransactionManager;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

// 대사 판정 규칙과 실패 경로 (V33) — 토스 응답이 이상할 때 정상 결제를 불일치로 만들지 않는지
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT) // 공통 기본 응답을 @BeforeEach에 모아 둠
class ReconciliationServiceTest {

    private static final LocalDate DATE = LocalDate.of(2026, 12, 23);
    private static final LocalDateTime APPROVED_AT = DATE.atTime(12, 0);
    private static final String KEY = "pk_1";
    private static final String ORDER_ID = "order-7-0123456789abcdef";
    private static final InternalState PAID = new InternalState(7L, 36000L, 36000L, APPROVED_AT, 0, 0, false, false);

    @Mock private TossPaymentsClient toss;
    @Mock private ReconciliationQueryRepository queryRepository;
    @Mock private ReconciliationRunRepository runRepository;
    @Mock private ReconciliationMismatchRepository mismatchRepository;
    @Mock private PlatformTransactionManager transactionManager;

    private final SimpleMeterRegistry meterRegistry = new SimpleMeterRegistry();
    private ReconciliationService service;

    @BeforeEach
    void setUp() {
        given(toss.enabled()).willReturn(true);
        given(toss.mode()).willReturn(TossPaymentsProperties.Mode.REAL);
        given(runRepository.save(any())).willAnswer(i -> i.getArgument(0));
        given(queryRepository.findKeysMovedBetween(any(), any())).willReturn(List.of(KEY));
        given(queryRepository.findStates(any(), any(), any())).willReturn(Map.of(KEY, PAID));
        DistributedLock lock = (name, atMost, atLeast, task) -> {
            task.run();
            return true;
        };
        Clock clock = Clock.fixed(Instant.parse("2026-12-23T17:30:00Z"), ZoneId.of("Asia/Seoul")); // 24일 02:30
        service = new ReconciliationService(toss, queryRepository,
                new ReconciliationRecorder(runRepository, mismatchRepository, clock, meterRegistry, transactionManager), lock,
                new ReconciliationProperties(true, Duration.ofMinutes(30), Duration.ofHours(2), 3, 2, 3,
                        Duration.ofSeconds(60), Duration.ofMinutes(30)),
                clock, meterRegistry);
    }

    @Test
    void 목록과_내부_기록이_맞으면_결제를_따로_조회하지_않고_일치로_본다() {
        transactions(tx("t1", KEY, ORDER_ID, "DONE", 36000, "2026-12-23T12:00:00+09:00"));

        ReconciliationRun run = service.reconcile(DATE).orElseThrow();

        assertThat(run.getStatus()).isEqualTo(ReconciliationRunStatus.COMPLETED);
        assertThat(run.getMismatchCount()).isZero();
        assertThat(run.getComparedApprovedAmount()).isEqualTo(36000);
        verify(toss, never()).getPayment(anyString());
    }

    @Test
    void 취소_거래_금액이_음수로_와도_양수로_와도_같은_결과다() {
        InternalState canceled = new InternalState(7L, 36000L, 0L, APPROVED_AT, 36000, 36000, false, false);
        given(queryRepository.findStates(any(), any(), any())).willReturn(Map.of(KEY, canceled));
        for (long amount : new long[]{36000, -36000}) {
            transactions(tx("t1", KEY, ORDER_ID, "DONE", 36000, "2026-12-23T12:00:00+09:00"),
                    tx("t2", KEY, ORDER_ID, "CANCELED", amount, "2026-12-23T12:10:00+09:00"));
            given(toss.getTransactions(any(), any(), eq("t2"), anyInt(), any())).willReturn(List.of());

            ReconciliationRun run = service.reconcile(DATE).orElseThrow();

            assertThat(run.getMismatchCount()).isZero();
            assertThat(run.getComparedCanceledAmount()).isEqualTo(36000);
        }
    }

    @Test
    void 목록에_없어도_결제_조회에서_정상이면_불일치가_아니다() {
        transactions(); // 자정 전후 시각 차이 등으로 그날 목록에서 빠진 경우
        given(toss.getPayment(KEY)).willReturn(payment("DONE", 36000L, 36000L));

        assertThat(service.reconcile(DATE).orElseThrow().getMismatchCount()).isZero();
    }

    @Test
    void 거래_조회가_실패하면_불일치를_만들지_않고_FAILED로_남긴다() {
        given(toss.getTransactions(any(), any(), any(), anyInt(), any()))
                .willThrow(new TossUnknownResultException("시간 초과"));

        ReconciliationRun run = service.reconcile(DATE).orElseThrow();

        assertThat(run.getStatus()).isEqualTo(ReconciliationRunStatus.FAILED);
        assertThat(run.getError()).contains("시간 초과");
        verify(mismatchRepository, never()).save(any());
    }

    @Test
    void 결제_조회가_키_오류로_거절되면_토스에_없는_결제로_보지_않고_FAILED로_남긴다() {
        transactions();
        given(toss.getPayment(KEY)).willThrow(new TossApiException(401, "UNAUTHORIZED_KEY", ""));

        assertThat(service.reconcile(DATE).orElseThrow().getStatus()).isEqualTo(ReconciliationRunStatus.FAILED);
        verify(mismatchRepository, never()).save(any());
    }

    @Test
    void 조회하는_사이_환불되면_서로_다른_시점을_비교하지_않고_판정을_미룬다() {
        transactions();
        InternalState refunded = new InternalState(7L, 36000L, 30000L, APPROVED_AT, 0, 6000, false, false);
        given(queryRepository.findStates(any(), any(), any()))
                .willReturn(Map.of(KEY, PAID), Map.of(KEY, PAID), Map.of(KEY, refunded));
        given(toss.getPayment(KEY)).willReturn(payment("DONE", 36000L, 36000L));

        ReconciliationRun run = service.reconcile(DATE).orElseThrow();

        assertThat(run.getInProgressCount()).isEqualTo(1);
        assertThat(run.getMismatchCount()).isZero();
    }

    @Test
    void 여러_페이지를_끝까지_읽고_다른_서비스와_다른_날짜의_거래는_뺀다() {
        given(queryRepository.findKeysMovedBetween(any(), any())).willReturn(List.of());
        given(queryRepository.findStates(any(), any(), any())).willReturn(Map.of(KEY, PAID));
        transactions(tx("t1", KEY, ORDER_ID, "DONE", 36000, "2026-12-23T12:00:00+09:00"),
                tx("t2", "pk_other", "other-shop-1", "DONE", 5000, "2026-12-23T12:01:00+09:00"));
        given(toss.getTransactions(any(), any(), eq("t2"), eq(2), any())).willReturn(List.of(
                tx("t3", "pk_next_day", "order-8-0123456789abcdef", "DONE", 9000, "2026-12-24T00:00:00+09:00")));

        ReconciliationRun run = service.reconcile(DATE).orElseThrow();

        assertThat(run.getCheckedCount()).isEqualTo(1);
        assertThat(run.getIgnoredCount()).isEqualTo(1);
        assertThat(run.getComparedApprovedAmount()).isEqualTo(36000);
    }

    @Test
    void 다음_페이지로_넘어가지_않으면_일부만_비교하지_않고_FAILED로_남긴다() {
        List<TossTransaction> same = List.of(
                tx("t1", KEY, ORDER_ID, "DONE", 36000, "2026-12-23T12:00:00+09:00"),
                tx("t2", "pk_2", "order-8-0123456789abcdef", "DONE", 1000, "2026-12-23T12:00:00+09:00"));
        given(toss.getTransactions(any(), any(), any(), anyInt(), any())).willReturn(same);

        assertThat(service.reconcile(DATE).orElseThrow().getStatus()).isEqualTo(ReconciliationRunStatus.FAILED);
    }

    @Test
    void 자동_실행은_끝나지_않은_날짜만_대사하고_가짜_PG에서는_돌지_않는다() {
        transactions(tx("t1", KEY, ORDER_ID, "DONE", 36000, "2026-12-23T12:00:00+09:00"));
        given(toss.getPayment(KEY)).willReturn(payment("DONE", 36000L, 36000L));
        for (LocalDate done : new LocalDate[]{DATE.minusDays(2), DATE.minusDays(1)}) {
            given(runRepository.existsByKindAndTargetDateAndStatusAndInProgressCount(ReconciliationKind.TOSS, done, ReconciliationRunStatus.COMPLETED, 0))
                    .willReturn(true);
            given(runRepository.existsByKindAndTargetDateAndStatus(ReconciliationKind.TOSS, done, ReconciliationRunStatus.COMPLETED)).willReturn(true);
        }
        assertThat(meterRegistry.get("reconciliation.overdue.dates").gauge().value()).isEqualTo(1);

        given(toss.mode()).willReturn(TossPaymentsProperties.Mode.FAKE);
        service.reconcileDue();
        verify(runRepository, never()).save(any());

        given(toss.mode()).willReturn(TossPaymentsProperties.Mode.REAL);
        service.reconcileDue();
        verify(runRepository).save(any()); // 23일 1건만
    }

    @Test
    void 판정_규칙() {
        assertThat(judge(PAID, payment("DONE", 36000L, 36000L)).type()).isNull();
        assertThat(judge(PAID, null).type()).isEqualTo(ReconciliationMismatchType.INTERNAL_ONLY);
        assertThat(judge(PAID, payment("EXPIRED", 36000L, 36000L)).type())
                .isEqualTo(ReconciliationMismatchType.INTERNAL_ONLY);
        assertThat(judge(PAID, payment("DONE", 35000L, 35000L)).type())
                .isEqualTo(ReconciliationMismatchType.AMOUNT_MISMATCH);

        Verdict balance = judge(PAID, payment("PARTIAL_CANCELED", 36000L, 30000L));
        assertThat(balance.type()).isEqualTo(ReconciliationMismatchType.BALANCE_MISMATCH);
        assertThat(balance.internalAmount()).isEqualTo(36000);
        assertThat(balance.pgAmount()).isEqualTo(30000);

        Verdict pgOnly = judge(null, payment("DONE", 36000L, 36000L));
        assertThat(pgOnly.type()).isEqualTo(ReconciliationMismatchType.PG_ONLY);
        assertThat(pgOnly.orderId()).isEqualTo(7);
        assertThat(judge(null, payment("CANCELED", 36000L, 0L)).type()).isNull(); // 보상 취소가 끝난 승인
        assertThat(judge(null, null).type()).isNull();
    }

    private static Verdict judge(InternalState state, TossPayment payment) {
        return ReconciliationService.judge(state, payment, ORDER_ID);
    }

    private void transactions(TossTransaction... first) {
        given(toss.getTransactions(any(), any(), eq(null), anyInt(), any())).willReturn(List.of(first));
    }

    private static TossTransaction tx(String key, String paymentKey, String orderId, String status, long amount, String at) {
        return new TossTransaction(key, paymentKey, orderId, status, at, amount);
    }

    private static TossPayment payment(String status, Long total, Long balance) {
        return new TossPayment(KEY, ORDER_ID, status, total, balance, "카드", null);
    }
}
