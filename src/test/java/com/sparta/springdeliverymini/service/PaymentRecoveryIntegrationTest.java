package com.sparta.springdeliverymini.service;

import java.time.Duration;
import com.sparta.springdeliverymini.TestAddresses;
import com.sparta.springdeliverymini.TestcontainersConfiguration;
import com.sparta.springdeliverymini.dto.PaymentRequest;
import com.sparta.springdeliverymini.dto.TossConfirmRequest;
import com.sparta.springdeliverymini.entity.*;
import com.sparta.springdeliverymini.exception.ApiException;
import com.sparta.springdeliverymini.exception.ErrorCode;
import com.sparta.springdeliverymini.pg.FakeTossPaymentsClient;
import com.sparta.springdeliverymini.pg.FakeTossPaymentsClient.Scenario;
import com.sparta.springdeliverymini.pg.TossUnknownResultException;
import com.sparta.springdeliverymini.repository.*;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.awaitility.Awaitility.await;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

// 결과를 모르는 승인 자동 복구를 실제 PostgreSQL + 가짜 PG로 검증 (V32)
// 핵심: 승인된 돈은 결제로 기록되거나 돌려주거나 둘 중 하나. 둘 다이거나 둘 다 아닌 경우가 없어야 함
// 시간 경과는 시도 행의 시각을 SQL로 앞당겨 재현
@SpringBootTest(properties = "toss.payments.mode=fake")
@AutoConfigureMockMvc // FakeTossPaymentIntegrationTest와 같은 설정 → 컨텍스트 재사용
@Import(TestcontainersConfiguration.class)
class PaymentRecoveryIntegrationTest {

    private static final long TOTAL = 36000;
    private static final String CUSTOMER = "customer1";

    @Autowired private PgCancelDispatcher pgCancelDispatcher;
    @Autowired private FakeTossPaymentsClient fakeToss;
    @Autowired private PaymentRecoveryProcessor processor;
    @Autowired private PaymentAttemptService paymentAttemptService;
    @Autowired private TossPaymentService tossPaymentService;
    @Autowired private PaymentService paymentService;
    @Autowired private OrderService orderService;
    @Autowired private JdbcTemplate jdbc;

    @Autowired private UserRepository userRepository;
    @Autowired private StoreRepository storeRepository;
    @Autowired private MenuRepository menuRepository;
    @Autowired private OrderRepository orderRepository;
    @Autowired private PaymentRepository paymentRepository;
    @Autowired private PgCancelRequestRepository pgCancelRequestRepository;
    @Autowired private PaymentAttemptRepository paymentAttemptRepository;

    private Order order;

    @BeforeEach
    void setUp() {
        User customer = userRepository.save(new User(CUSTOMER, "encoded-password", Role.CUSTOMER));
        User owner = userRepository.save(new User("owner1", "encoded-password", Role.OWNER));
        Store store = storeRepository.save(new Store("치킨집", owner));
        Menu menu = menuRepository.save(new Menu("후라이드 치킨", 18000, "바삭한 치킨", store));
        Order newOrder = new Order(customer, store, TestAddresses.seoul(), OrderStatus.ORDER_REQUEST);
        newOrder.addItem(menu, 2);
        order = orderRepository.save(newOrder);
    }

    // 커밋 직후 취소는 전용 스레드에서 함(PgCancelDispatcher) → 결과를 확인하기 전에 끝나기를 기다림
    private void awaitPgCancel() {
        await().atMost(Duration.ofSeconds(10)).until(() -> pgCancelDispatcher.pending() == 0);
    }

    @AfterEach
    void tearDown() {
        awaitPgCancel();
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
    void 승인_직후_서버가_죽어도_복구_작업이_결제로_기록하고_알림_이벤트를_남긴다() {
        TossConfirmRequest request = approvedButNotRecorded();

        makeDue(request);
        assertThat(processor.processDue()).isEqualTo(1);

        Payment payment = paymentRepository.findWithOrderByPgPaymentKey(request.paymentKey()).orElseThrow();
        assertThat(payment.getAmount()).isEqualTo(TOTAL);
        assertThat(payment.getOrder().getStatus()).isEqualTo(OrderStatus.PAYMENT_COMPLETED);
        assertThat(status(request)).isEqualTo(PaymentAttemptStatus.RECORDED);
        assertThat(jdbc.queryForObject(
                "SELECT count(*) FROM outbox_events WHERE event_type = 'PAYMENT_COMPLETED'", Long.class)).isEqualTo(1);
        assertThat(pgCancelRequestRepository.count()).isZero();
        assertThat(processor.processDue()).isZero(); // 끝난 시도는 다시 보지 않음

        // 고객이 뒤늦게 같은 요청을 다시 보내면 복구된 결제를 돌려줌
        assertThat(tossPaymentService.confirm(request, CUSTOMER, null, null).replayed()).isTrue();
        assertThat(paymentRepository.count()).isEqualTo(1);
    }

    @Test
    void 확인할_시각이_되지_않은_시도는_건드리지_않는다() {
        TossConfirmRequest request = approvedButNotRecorded(); // 첫 확인은 1분 뒤

        assertThat(processor.processDue()).isZero();
        assertThat(status(request)).isEqualTo(PaymentAttemptStatus.REQUESTED);
    }

    @Test
    void 그_사이_주문이_취소됐으면_기록하지_않고_돈을_돌려준다() {
        TossConfirmRequest request = approvedButNotRecorded();
        orderService.cancelOrder(order.getId(), CUSTOMER);
        awaitPgCancel();

        makeDue(request);
        processor.processDue();
        awaitPgCancel();

        assertRefundedWithoutPayment(request);
    }

    @Test
    void 다른_결제로_이미_결제된_주문이면_누락된_승인만_돌려주고_기존_결제는_그대로다() {
        TossConfirmRequest lost = approvedButNotRecorded();
        paymentService.pay(new PaymentRequest(order.getId(), "CARD"), CUSTOMER);

        makeDue(lost);
        processor.processDue();
        awaitPgCancel();

        assertThat(status(lost)).isEqualTo(PaymentAttemptStatus.COMPENSATED);
        assertThat(fakeToss.getPayment(lost.paymentKey()).isCanceled()).isTrue();
        assertThat(paymentRepository.findByOrderId(order.getId()).orElseThrow().getStatus())
                .isEqualTo(PaymentStatus.COMPLETED);
    }

    @Test
    void 너무_늦게_발견한_승인은_돌려주고_이후_같은_승인_요청이_와도_기록하지_않는다() {
        TossConfirmRequest request = approvedButNotRecorded();
        jdbc.update("UPDATE payment_attempts SET requested_at = requested_at - interval '31 minutes'");

        makeDue(request);
        processor.processDue();
        awaitPgCancel();
        assertRefundedWithoutPayment(request);

        // 주문은 아직 결제 전이고 토스는 같은 멱등 키에 처음 승인 응답을 돌려주므로, 막지 않으면 기록돼 버림
        assertThatThrownBy(() -> tossPaymentService.confirm(request, CUSTOMER, null, null))
                .isInstanceOfSatisfying(ApiException.class,
                        e -> assertThat(e.getCode()).isEqualTo(ErrorCode.PG_PAYMENT_REJECTED));
        assertThat(paymentRepository.count()).isZero();
    }

    @Test
    void 승인되지_않은_결제는_대신_승인하지_않고_다시_확인하다가_한도에_닿으면_운영자에게_넘긴다() {
        TossConfirmRequest request = request(Scenario.SUCCESS);
        paymentAttemptService.begin(request); // 승인 요청이 토스에 닿기 전에 서버가 죽음

        makeDue(request);
        processor.processDue();
        awaitPgCancel();

        PaymentAttempt attempt = paymentAttemptRepository.findByPaymentKey(request.paymentKey()).orElseThrow();
        assertThat(attempt.isOpen()).isTrue();
        assertThat(attempt.getCheckCount()).isEqualTo(1);
        assertThat(fakeToss.getPayment(request.paymentKey()).isDone()).isFalse(); // 새로 청구하지 않음

        jdbc.update("UPDATE payment_attempts SET check_count = 11");
        makeDue(request);
        processor.processDue();
        awaitPgCancel();
        assertThat(status(request)).isEqualTo(PaymentAttemptStatus.NEEDS_REVIEW);
        assertThat(processor.processDue()).isZero();
    }

    @Test
    void 승인_금액이_시도와_다르면_자동으로_고치지_않고_운영자에게_넘긴다() {
        TossConfirmRequest request = approvedButNotRecorded();
        jdbc.update("UPDATE payment_attempts SET amount = 1000");

        makeDue(request);
        processor.processDue();
        awaitPgCancel();

        assertThat(status(request)).isEqualTo(PaymentAttemptStatus.NEEDS_REVIEW);
        assertThat(paymentRepository.count()).isZero();
        assertThat(pgCancelRequestRepository.count()).isZero();
    }

    @Test
    void 정상_승인은_기록과_함께_완료되고_카드_거절은_거절로_끝난다() {
        TossConfirmRequest rejected = request(Scenario.CARD_REJECTED);
        assertThatThrownBy(() -> tossPaymentService.confirm(rejected, CUSTOMER, null, null))
                .isInstanceOf(ApiException.class);
        assertThat(status(rejected)).isEqualTo(PaymentAttemptStatus.REJECTED);

        TossConfirmRequest approved = request(Scenario.SUCCESS);
        tossPaymentService.confirm(approved, CUSTOMER, null, null);
        assertThat(status(approved)).isEqualTo(PaymentAttemptStatus.RECORDED);
    }

    @Test
    void PG_지연으로_503이_난_뒤_고객이_다시_요청하면_기록된다() {
        TossConfirmRequest request = request(Scenario.PG_DELAYED);
        assertThatThrownBy(() -> tossPaymentService.confirm(request, CUSTOMER, null, null))
                .isInstanceOfSatisfying(ApiException.class,
                        e -> assertThat(e.getCode()).isEqualTo(ErrorCode.PG_RESULT_UNKNOWN));
        assertThat(status(request)).isEqualTo(PaymentAttemptStatus.UNKNOWN);

        tossPaymentService.confirm(request, CUSTOMER, null, null);
        assertThat(status(request)).isEqualTo(PaymentAttemptStatus.RECORDED);
    }

    @RepeatedTest(5)
    void 복구_작업과_고객_재시도가_동시에_실행돼도_결제는_한_번만_기록되고_취소되지_않는다() throws Exception {
        TossConfirmRequest request = approvedButNotRecorded();
        makeDue(request);

        race(() -> processor.processDue(), () -> tossPaymentService.confirm(request, CUSTOMER, null, null));

        assertThat(paymentRepository.count()).isEqualTo(1);
        assertThat(status(request)).isEqualTo(PaymentAttemptStatus.RECORDED);
        assertThat(pgCancelRequestRepository.count()).isZero();
        assertThat(fakeToss.getPayment(request.paymentKey()).isDone()).isTrue();
    }

    @RepeatedTest(5)
    void 늦은_승인의_취소와_고객_재시도가_겹쳐도_기록과_취소_중_하나만_일어난다() throws Exception {
        TossConfirmRequest request = approvedButNotRecorded();
        jdbc.update("UPDATE payment_attempts SET requested_at = requested_at - interval '31 minutes'");
        makeDue(request);

        race(() -> processor.processDue(), () -> {
            try {
                tossPaymentService.confirm(request, CUSTOMER, null, null);
            } catch (ApiException e) {
                assertThat(e.getCode()).isEqualTo(ErrorCode.PG_PAYMENT_REJECTED); // 취소가 먼저 끝난 경우
            }
        });

        boolean recorded = paymentRepository.count() == 1;
        assertThat(fakeToss.getPayment(request.paymentKey()).isCanceled()).isEqualTo(!recorded);
        assertThat(status(request))
                .isEqualTo(recorded ? PaymentAttemptStatus.RECORDED : PaymentAttemptStatus.COMPENSATED);
    }

    // 토스에서는 승인됐지만 서버가 응답을 받지 못하고 멈춘 상태
    private TossConfirmRequest approvedButNotRecorded() {
        TossConfirmRequest request = request(Scenario.RESPONSE_LOST);
        paymentAttemptService.begin(request);
        assertThatThrownBy(() -> fakeToss.confirm(request.paymentKey(), request.tossOrderId(), request.amount(),
                TossPaymentService.confirmIdempotencyKey(request))).isInstanceOf(TossUnknownResultException.class);
        return request;
    }

    private TossConfirmRequest request(Scenario scenario) {
        String tossOrderId = tossPaymentService.checkout(order.getId(), CUSTOMER).tossOrderId();
        return new TossConfirmRequest(order.getId(), fakeToss.authorize(tossOrderId, TOTAL, scenario), tossOrderId, TOTAL);
    }

    private void makeDue(TossConfirmRequest request) {
        jdbc.update("UPDATE payment_attempts SET next_check_at = now() - interval '1 day' WHERE payment_key = ?",
                request.paymentKey());
    }

    private PaymentAttemptStatus status(TossConfirmRequest request) {
        return paymentAttemptRepository.findByPaymentKey(request.paymentKey()).orElseThrow().getStatus();
    }

    private void assertRefundedWithoutPayment(TossConfirmRequest request) {
        assertThat(paymentRepository.count()).isZero();
        assertThat(status(request)).isEqualTo(PaymentAttemptStatus.COMPENSATED);
        assertThat(pgCancelRequestRepository.findAllByPaymentKeyOrderByIdAsc(request.paymentKey()))
                .singleElement().satisfies(r -> assertThat(r.getStatus()).isEqualTo(PgCancelStatus.DONE));
        assertThat(fakeToss.getPayment(request.paymentKey()).isCanceled()).isTrue();
    }

    private void race(Runnable first, Runnable second) throws Exception {
        CountDownLatch start = new CountDownLatch(1);
        CompletableFuture<?>[] tasks = new CompletableFuture<?>[2];
        Runnable[] runnables = {first, second};
        for (int i = 0; i < 2; i++) {
            Runnable task = runnables[i];
            tasks[i] = CompletableFuture.runAsync(() -> {
                try {
                    start.await();
                } catch (InterruptedException e) {
                    throw new IllegalStateException(e);
                }
                task.run();
            });
        }
        start.countDown();
        CompletableFuture.allOf(tasks).get(30, TimeUnit.SECONDS);
        awaitPgCancel();
    }
}
