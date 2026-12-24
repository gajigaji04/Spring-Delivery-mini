package com.sparta.springdeliverymini.service;

import java.time.Duration;
import com.sparta.springdeliverymini.TestAddresses;
import com.sparta.springdeliverymini.TestcontainersConfiguration;
import com.sparta.springdeliverymini.dto.PageQuery;
import com.sparta.springdeliverymini.dto.PaymentAttemptResponse;
import com.sparta.springdeliverymini.dto.ReconciliationMismatchResponse;
import com.sparta.springdeliverymini.dto.TossConfirmRequest;
import com.sparta.springdeliverymini.entity.*;
import com.sparta.springdeliverymini.exception.ApiException;
import com.sparta.springdeliverymini.exception.InvalidPaymentStatusException;
import com.sparta.springdeliverymini.pg.FakeTossPaymentsClient;
import com.sparta.springdeliverymini.repository.*;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;

import java.time.Clock;
import java.time.LocalDate;
import java.util.List;

import static org.awaitility.Awaitility.await;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

// 토스 일 대사를 실제 PostgreSQL + 가짜 PG로 검증 (V33) — 불일치 발견 → 원인 해결 → 자동 해결까지
// 가짜 PG의 거래는 지금 시각에 생기므로 오늘 날짜를 대사 (관리자 API는 어제까지만 허용)
@SpringBootTest(properties = "toss.payments.mode=fake")
@AutoConfigureMockMvc // FakeTossPaymentIntegrationTest와 같은 설정 → 컨텍스트 재사용
@Import(TestcontainersConfiguration.class)
class ReconciliationIntegrationTest {

    private static final long TOTAL = 36000;
    private static final String CUSTOMER = "customer1";

    @Autowired private PgCancelDispatcher pgCancelDispatcher;
    @Autowired private FakeTossPaymentsClient fakeToss;
    @Autowired private ReconciliationService reconciliationService;
    @Autowired private AdminReconciliationService adminReconciliationService;
    @Autowired private PaymentAttemptService paymentAttemptService;
    @Autowired private AdminPaymentAttemptService adminPaymentAttemptService;
    @Autowired private PaymentRecoveryProcessor paymentRecoveryProcessor;
    @Autowired private TossPaymentService tossPaymentService;
    @Autowired private OrderService orderService;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private Clock clock;

    @Autowired private UserRepository userRepository;
    @Autowired private StoreRepository storeRepository;
    @Autowired private MenuRepository menuRepository;
    @Autowired private OrderRepository orderRepository;
    @Autowired private PaymentRepository paymentRepository;
    @Autowired private PgCancelRequestRepository pgCancelRequestRepository;
    @Autowired private PaymentAttemptRepository paymentAttemptRepository;
    @Autowired private ReconciliationRunRepository runRepository;
    @Autowired private ReconciliationMismatchRepository mismatchRepository;

    private User customer;
    private Store store;
    private Menu menu;
    private ReconciliationRun before; // 같은 컨텍스트의 다른 테스트가 가짜 PG에 남긴 거래를 빼고 비교하기 위한 기준

    @BeforeEach
    void setUp() {
        customer = userRepository.save(new User(CUSTOMER, "encoded-password", Role.CUSTOMER));
        User owner = userRepository.save(new User("owner1", "encoded-password", Role.OWNER));
        userRepository.save(new User("admin1", "encoded-password", Role.ADMIN));
        store = storeRepository.save(new Store("치킨집", owner));
        menu = menuRepository.save(new Menu("후라이드 치킨", 18000, "바삭한 치킨", store));
        before = reconcile();
    }

    // 커밋 직후 취소는 전용 스레드에서 함(PgCancelDispatcher) → 결과를 확인하기 전에 끝나기를 기다림
    private void awaitPgCancel() {
        await().atMost(Duration.ofSeconds(10)).until(() -> pgCancelDispatcher.pending() == 0);
    }

    @AfterEach
    void tearDown() {
        awaitPgCancel();
        mismatchRepository.deleteAllInBatch();
        runRepository.deleteAllInBatch();
        pgCancelRequestRepository.deleteAllInBatch();
        paymentRepository.deleteAllInBatch();
        paymentAttemptRepository.deleteAllInBatch();
        orderRepository.deleteAllInBatch();
        menuRepository.deleteAllInBatch();
        storeRepository.deleteAllInBatch();
        userRepository.deleteAllInBatch();
        jdbc.update("DELETE FROM outbox_events");
    }

    @Test
    void 정상_결제와_주문_취소로_돌려준_결제는_일치한다() {
        String paid = pay();
        TossConfirmRequest canceled = authorize();
        tossPaymentService.confirm(canceled, CUSTOMER, null, null);
        orderService.cancelOrder(canceled.orderId(), CUSTOMER);
        awaitPgCancel();

        ReconciliationRun run = reconcile();

        assertThat(run.getStatus()).isEqualTo(ReconciliationRunStatus.COMPLETED);
        assertThat(mismatches(paid)).isEmpty();
        assertThat(mismatches(canceled.paymentKey())).isEmpty();
        assertThat(run.getInternalApprovedAmount()).isEqualTo(TOTAL * 2);
        assertThat(run.getInternalCanceledAmount()).isEqualTo(TOTAL);
        assertThat(run.getComparedApprovedAmount() - before.getComparedApprovedAmount()).isEqualTo(TOTAL * 2);
        assertThat(run.getComparedCanceledAmount() - before.getComparedCanceledAmount()).isEqualTo(TOTAL);
    }

    @Test
    void 토스에만_있는_결제를_찾고_결제가_기록되면_다음_대사에서_자동으로_해결된다() {
        TossConfirmRequest lost = authorize();
        fakeToss.confirm(lost.paymentKey(), lost.tossOrderId(), TOTAL, TossPaymentService.confirmIdempotencyKey(lost));

        reconcile();
        reconcile(); // 여러 번 대사해도 열린 불일치는 1건

        assertThat(mismatches(lost.paymentKey())).singleElement().satisfies(m -> {
            assertThat(m.getType()).isEqualTo(ReconciliationMismatchType.PG_ONLY);
            assertThat(m.getStatus()).isEqualTo(ReconciliationMismatchStatus.OPEN);
            assertThat(m.getOrderId()).isEqualTo(lost.orderId());
            assertThat(m.getInternalAmount()).isNull();
            assertThat(m.getComparedAmount()).isEqualTo(TOTAL);
        });
        assertThat(paymentRepository.count()).isZero(); // 찾기만 하고 고치지 않음

        tossPaymentService.confirm(lost, CUSTOMER, null, null);
        reconcile();

        assertThat(mismatches(lost.paymentKey())).singleElement().satisfies(m -> {
            assertThat(m.getStatus()).isEqualTo(ReconciliationMismatchStatus.RESOLVED);
            assertThat(m.getResolvedAt()).isNotNull();
        });
    }

    @Test
    void 토스에_없는_내부_결제를_찾는다() {
        String key = pay();
        jdbc.update("UPDATE payments SET pg_payment_key = 'fake_not_in_pg' WHERE pg_payment_key = ?", key);

        reconcile();

        assertThat(mismatches("fake_not_in_pg")).singleElement()
                .satisfies(m -> assertThat(m.getType()).isEqualTo(ReconciliationMismatchType.INTERNAL_ONLY));
        assertThat(mismatches(key)).singleElement()
                .satisfies(m -> assertThat(m.getType()).isEqualTo(ReconciliationMismatchType.PG_ONLY));
    }

    @Test
    void 토스에서만_부분_취소되면_남은_금액이_다르다고_알리고_전날_불일치도_다시_확인한다() {
        String key = pay();
        fakeToss.cancel(key, "토스 관리자 화면에서 취소", 6000L, "manual-1");
        reconcile();

        assertThat(mismatches(key)).singleElement().satisfies(m -> {
            assertThat(m.getType()).isEqualTo(ReconciliationMismatchType.BALANCE_MISMATCH);
            assertThat(m.getInternalAmount()).isEqualTo(TOTAL);
            assertThat(m.getComparedAmount()).isEqualTo(30000);
        });

        // 다른 날짜를 대사해도 열린 불일치는 함께 다시 확인 → 달라진 금액이 반영됨
        fakeToss.cancel(key, "토스 관리자 화면에서 취소", 5000L, "manual-2");
        reconciliationService.reconcile(LocalDate.now(clock).minusDays(5)).orElseThrow();
        assertThat(mismatches(key)).singleElement().satisfies(m -> assertThat(m.getComparedAmount()).isEqualTo(25000));
    }

    @Test
    void 승인_복구가_진행_중이면_판정을_미룬다() {
        TossConfirmRequest request = authorize();
        paymentAttemptService.begin(request);
        fakeToss.confirm(request.paymentKey(), request.tossOrderId(), TOTAL, null);

        ReconciliationRun run = reconcile();

        assertThat(run.getInProgressCount()).isEqualTo(1);
        assertThat(mismatches(request.paymentKey())).isEmpty();
    }

    @Test
    void 확인이_필요한_승인은_다시_확인하면_복구되고_닫아도_돈이_남아_있으면_대사가_찾는다() {
        TossConfirmRequest first = needsReview();
        TossConfirmRequest second = needsReview();
        List<PaymentAttemptResponse> waiting = adminPaymentAttemptService
                .getAttempts(PaymentAttemptStatus.NEEDS_REVIEW, PageQuery.of(0, 20), "admin1").getContent();
        assertThat(waiting).extracting(PaymentAttemptResponse::paymentKey)
                .containsExactly(second.paymentKey(), first.paymentKey());

        // 다시 확인 → 복구 작업이 결제로 기록
        Long firstId = waiting.get(1).id();
        assertThat(adminPaymentAttemptService.recheck(firstId, "admin1").handledBy()).isEqualTo("admin1");
        assertThatThrownBy(() -> adminPaymentAttemptService.recheck(firstId, "admin1"))
                .isInstanceOf(InvalidPaymentStatusException.class);
        paymentRecoveryProcessor.processDue();
        awaitPgCancel();
        assertThat(paymentAttemptRepository.findByPaymentKey(first.paymentKey()).orElseThrow().getStatus())
                .isEqualTo(PaymentAttemptStatus.RECORDED);

        // 닫기 → 토스에 돈이 남아 있으면 PG_ONLY로 드러남
        assertThat(adminPaymentAttemptService.close(waiting.getFirst().id(), "토스에서 취소함", "admin1").status())
                .isEqualTo(PaymentAttemptStatus.CLOSED);
        reconcile();
        assertThat(mismatches(second.paymentKey())).singleElement()
                .satisfies(m -> assertThat(m.getType()).isEqualTo(ReconciliationMismatchType.PG_ONLY));
        assertThatThrownBy(() -> adminPaymentAttemptService.close(firstId, "x", CUSTOMER))
                .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.getStatus()).isEqualTo(HttpStatus.FORBIDDEN));
    }

    // 토스에서는 승인됐지만 자동으로 판단하지 못한 시도
    private TossConfirmRequest needsReview() {
        TossConfirmRequest request = authorize();
        paymentAttemptService.begin(request);
        fakeToss.confirm(request.paymentKey(), request.tossOrderId(), TOTAL, null);
        jdbc.update("UPDATE payment_attempts SET status = 'NEEDS_REVIEW', last_error = '시간 초과' WHERE payment_key = ?",
                request.paymentKey());
        return request;
    }

    @Test
    void 관리자는_어제까지만_실행하고_불일치를_조회하며_다른_역할은_403이다() {
        TossConfirmRequest lost = authorize();
        fakeToss.confirm(lost.paymentKey(), lost.tossOrderId(), TOTAL, null);
        reconcile();

        LocalDate today = LocalDate.now(clock);
        assertThatThrownBy(() -> adminReconciliationService.run(ReconciliationKind.TOSS, today, "admin1"))
                .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.getStatus()).isEqualTo(HttpStatus.BAD_REQUEST));
        assertThat(adminReconciliationService.run(ReconciliationKind.TOSS, today.minusDays(1), "admin1").status())
                .isEqualTo(ReconciliationRunStatus.COMPLETED);
        assertThat(adminReconciliationService.getRuns(PageQuery.of(0, 1), "admin1").getContent().getFirst().targetDate())
                .isEqualTo(today.minusDays(1)); // 최신 실행이 위
        assertThat(adminReconciliationService.getMismatches(ReconciliationMismatchStatus.OPEN, PageQuery.of(0, 100), "admin1")
                .getContent()).extracting(ReconciliationMismatchResponse::referenceKey).contains(lost.paymentKey());
        assertThatThrownBy(() -> adminReconciliationService.getRuns(PageQuery.of(0, 20), CUSTOMER))
                .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.getStatus()).isEqualTo(HttpStatus.FORBIDDEN));
    }

    private ReconciliationRun reconcile() {
        return reconciliationService.reconcile(LocalDate.now(clock)).orElseThrow();
    }

    private String pay() {
        TossConfirmRequest request = authorize();
        tossPaymentService.confirm(request, CUSTOMER, null, null);
        return request.paymentKey();
    }

    // 새 주문의 결제창 인증까지
    private TossConfirmRequest authorize() {
        Order newOrder = new Order(customer, store, TestAddresses.seoul(), OrderStatus.ORDER_REQUEST);
        newOrder.addItem(menu, 2);
        Long orderId = orderRepository.save(newOrder).getId();
        String tossOrderId = tossPaymentService.checkout(orderId, CUSTOMER).tossOrderId();
        return new TossConfirmRequest(orderId,
                fakeToss.authorize(tossOrderId, TOTAL, FakeTossPaymentsClient.Scenario.SUCCESS), tossOrderId, TOTAL);
    }

    private List<ReconciliationMismatch> mismatches(String paymentKey) {
        return mismatchRepository.findAll().stream().filter(m -> m.getReferenceKey().equals(paymentKey)).toList();
    }
}
