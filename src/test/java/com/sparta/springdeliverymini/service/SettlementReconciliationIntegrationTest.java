package com.sparta.springdeliverymini.service;

import com.sparta.springdeliverymini.exception.InvalidMismatchStatusException;
import com.sparta.springdeliverymini.TestcontainersConfiguration;
import com.sparta.springdeliverymini.dto.*;
import com.sparta.springdeliverymini.entity.*;
import com.sparta.springdeliverymini.exception.ApiException;
import com.sparta.springdeliverymini.jwt.JwtProvider;
import com.sparta.springdeliverymini.repository.*;
import com.sparta.springdeliverymini.service.SettlementIntegrationTest.MutableClock;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

// 정산 대사를 실제 PostgreSQL로 검증 (V34) — 집계 코드와 따로 계산하므로 집계가 빠뜨린 결제도 찾는지
@SpringBootTest
@AutoConfigureMockMvc
@Import({TestcontainersConfiguration.class, SettlementIntegrationTest.MutableClockConfig.class})
class SettlementReconciliationIntegrationTest {

    private static final long PRICE = 10000; // 수수료 500, 정산액 9500 (5%)

    @Autowired private MutableClock clock;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private MockMvc mockMvc;
    @Autowired private JwtProvider jwtProvider;

    @Autowired private StoreService storeService;
    @Autowired private MenuService menuService;
    @Autowired private OrderService orderService;
    @Autowired private PaymentService paymentService;
    @Autowired private AdminPaymentService adminPaymentService;
    @Autowired private SettlementAggregationService aggregationService;

    @Autowired private UserRepository userRepository;
    @Autowired private StoreRepository storeRepository;
    @Autowired private MenuRepository menuRepository;
    @Autowired private OrderRepository orderRepository;
    @Autowired private PaymentRepository paymentRepository;
    @Autowired private PaymentRefundRepository paymentRefundRepository;
    @Autowired private SettlementRepository settlementRepository;
    @Autowired private SettlementStatusHistoryRepository settlementStatusHistoryRepository;
    @Autowired private SettlementAggregationFailureRepository settlementAggregationFailureRepository;
    @Autowired private SettlementRefundRepository settlementRefundRepository;
    @Autowired private SettlementCarryoverRepository settlementCarryoverRepository;

    @Autowired private SettlementReconciliationService reconciliationService;
    @Autowired private AdminReconciliationService adminReconciliationService;
    @Autowired private ReconciliationRunRepository runRepository;
    @Autowired private ReconciliationMismatchRepository mismatchRepository;

    private StoreResponse store;
    private MenuResponse menu;

    @BeforeEach
    void setUp() {
        clock.set(LocalDateTime.of(2026, 11, 1, 12, 0));
        userRepository.save(new User("admin", "encoded-password", Role.ADMIN));
        userRepository.save(new User("owner1", "encoded-password", Role.OWNER));
        userRepository.save(new User("customer1", "encoded-password", Role.CUSTOMER));
        store = storeService.createStore(new StoreCreateRequest("치킨집"), "owner1");
        menu = menuService.createMenu(new MenuCreateRequest(store.id(), "치킨", PRICE, null), "owner1");
    }

    @AfterEach
    void tearDown() {
        mismatchRepository.deleteAllInBatch(); // 처리한 관리자(users)를 가리킴
        runRepository.deleteAllInBatch();
        // FK 순서: 정산 연결 기록 → 환불 기록 → 정산 → 결제 → 주문 → 메뉴 → 매장 → 회원
        settlementStatusHistoryRepository.deleteAllInBatch();
        settlementAggregationFailureRepository.deleteAllInBatch();
        settlementCarryoverRepository.deleteAllInBatch();
        settlementRefundRepository.deleteAllInBatch();
        paymentRefundRepository.deleteAllInBatch();
        settlementRepository.deleteAllInBatch();
        paymentRepository.deleteAllInBatch();
        orderRepository.deleteAllInBatch();
        menuRepository.deleteAllInBatch();
        storeRepository.deleteAllInBatch();
        userRepository.deleteAllInBatch();
    }

    // deliveredAt에 배달완료된 주문의 결제 id
    private Long delivered(LocalDateTime deliveredAt) {
        clock.set(deliveredAt.minusHours(1));
        OrderResponse order = orderService.createOrder(new OrderCreateRequest(
                List.of(new OrderItemRequest(menu.id(), 1)), "06236", "서울 강남구 테헤란로 152", "101호"), "customer1");
        PaymentResponse payment = paymentService.pay(new PaymentRequest(order.id(), "CARD"), "customer1");
        orderService.statusOrder(order.id(), "owner1", OrderStatus.ORDER_ACCEPTED);
        clock.set(deliveredAt);
        orderService.statusOrder(order.id(), "owner1", OrderStatus.COOKING);
        orderService.statusOrder(order.id(), "owner1", OrderStatus.DELIVERING);
        orderService.statusOrder(order.id(), "owner1", OrderStatus.DELIVERY_COMPLETED);
        return payment.id();
    }

    private void aggregate(LocalDate date) {
        clock.set(date.plusDays(1).atTime(1, 10));
        aggregationService.aggregateDaily(date);
    }

    private Settlement settlement(LocalDate date) {
        return settlementRepository.findByStoreIdAndSettlementDate(store.id(), date).orElseThrow();
    }

    private static final LocalDate DAY = LocalDate.of(2026, 11, 5);

    private ReconciliationRun reconcile(LocalDate date) {
        return reconciliationService.reconcile(date).orElseThrow();
    }

    // 날짜가 끝나고 대사할 수 있는 시각으로
    private void afterClosing(LocalDate date) {
        clock.set(date.plusDays(1).atTime(2, 30));
    }

    private List<ReconciliationMismatchResponse> mismatches(ReconciliationMismatchStatus status) {
        return adminReconciliationService.getMismatches(status, PageQuery.of(0, 100), "admin").getContent();
    }

    @Test
    void 판매_환불_이월이_모두_정산과_맞으면_불일치가_없다() {
        Long paymentId = delivered(DAY.atTime(12, 0));
        delivered(DAY.atTime(13, 0));
        clock.set(DAY.atTime(15, 0));
        adminPaymentService.partialRefund(paymentId, 2000, "음료 누락", "admin"); // 당일 부분 환불
        aggregate(DAY);
        clock.set(DAY.plusDays(1).atTime(10, 0));
        adminPaymentService.partialRefund(paymentId, 3000, "식은 음식", "admin"); // 다음 날 환불 → 이월
        aggregate(DAY.plusDays(1));
        delivered(DAY.plusDays(2).atTime(12, 0));
        aggregate(DAY.plusDays(2)); // 이월 차감
        afterClosing(DAY.plusDays(2));

        reconciliationService.reconcileDue(); // 최근 3일

        assertThat(runRepository.findAll()).hasSize(3).allSatisfy(run -> {
            assertThat(run.getKind()).isEqualTo(ReconciliationKind.SETTLEMENT);
            assertThat(run.getStatus()).isEqualTo(ReconciliationRunStatus.COMPLETED);
            assertThat(run.getMismatchCount()).isZero();
            assertThat(run.getComparedApprovedAmount()).isEqualTo(run.getInternalApprovedAmount());
            assertThat(run.getComparedCanceledAmount()).isEqualTo(run.getInternalCanceledAmount());
        });
        assertThat(settlement(DAY.plusDays(2)).getCarriedInAmount()).isPositive();

        reconciliationService.reconcileDue(); // 끝난 날짜는 다시 돌지 않음
        assertThat(runRepository.count()).isEqualTo(3);
    }

    @Test
    void 정산이_빠진_매장을_찾고_재집계하면_다음_대사에서_해결된다() {
        delivered(DAY.atTime(12, 0));
        afterClosing(DAY);

        assertThat(reconcile(DAY).getMismatchCount()).isEqualTo(1);
        assertThat(reconcile(DAY).getMismatchCount()).isEqualTo(1);
        assertThat(mismatches(ReconciliationMismatchStatus.OPEN)).singleElement().satisfies(m -> {
            assertThat(m.type()).isEqualTo(ReconciliationMismatchType.SETTLEMENT_MISSING);
            assertThat(m.storeName()).isEqualTo("치킨집");
            assertThat(m.settlementDate()).isEqualTo(DAY);
            assertThat(m.internalAmount()).isEqualTo(9500);
            assertThat(m.comparedAmount()).isNull();
        });

        aggregationService.aggregateDaily(DAY);
        // 다른 날짜를 대사해도 열린 불일치의 날짜를 함께 다시 확인
        afterClosing(DAY.plusDays(1));
        assertThat(reconcile(DAY.plusDays(1)).getMismatchCount()).isZero();
        assertThat(mismatches(ReconciliationMismatchStatus.OPEN)).isEmpty();
        assertThat(mismatches(ReconciliationMismatchStatus.RESOLVED)).hasSize(1);
    }

    @Test
    void 정산에서_빠진_판매를_찾고_관리자가_닫으면_같은_내용으로는_다시_열리지_않는다() {
        delivered(DAY.atTime(12, 0));
        aggregate(DAY);
        // 부분 환불 결제를 빠뜨리던 예전 집계와 같은 결과를 만듦: 정산이 끝난 날짜에 정산되지 않은 판매가 있음
        Long missed = delivered(DAY.atTime(13, 0));
        afterClosing(DAY);

        reconcile(DAY);
        ReconciliationMismatchResponse found = mismatches(ReconciliationMismatchStatus.OPEN).getFirst();
        assertThat(found.type()).isEqualTo(ReconciliationMismatchType.SALES_MISMATCH);
        assertThat(found.internalAmount()).isEqualTo(19000);
        assertThat(found.comparedAmount()).isEqualTo(9500);
        assertThat(found.detail()).contains("원장 2건").contains("정산 1건");
        assertThat(settlement(DAY).getSettlementAmount()).isEqualTo(9500); // 찾기만 하고 고치지 않음

        adminReconciliationService.closeMismatch(found.id(), " 9,500원 별도 송금 ", "admin");
        assertThat(reconcile(DAY).getMismatchCount()).isZero();
        assertThat(mismatches(ReconciliationMismatchStatus.OPEN)).isEmpty();
        assertThat(mismatches(ReconciliationMismatchStatus.CLOSED)).singleElement().satisfies(m -> {
            assertThat(m.handledBy()).isEqualTo("admin");
            assertThat(m.handleNote()).isEqualTo("9,500원 별도 송금");
        });
        assertThatThrownBy(() -> adminReconciliationService.closeMismatch(found.id(), "다시", "admin"))
                .isInstanceOf(InvalidMismatchStatusException.class);

        // 금액이 달라지면 새 불일치
        jdbc.update("UPDATE orders SET delivered_at = ? WHERE id = (SELECT order_id FROM payments WHERE id = ?)",
                DAY.minusDays(1).atTime(13, 0), missed);
        delivered(DAY.atTime(14, 0));
        delivered(DAY.atTime(15, 0));
        afterClosing(DAY);
        assertThat(reconcile(DAY).getMismatchCount()).isEqualTo(1);
    }

    @Test
    void 연결_기록과_다른_환불_이월_금액과_차감되지_않은_환불을_찾는다() {
        Long paymentId = delivered(DAY.atTime(12, 0));
        aggregate(DAY);
        clock.set(DAY.plusDays(1).atTime(10, 0));
        adminPaymentService.partialRefund(paymentId, 3000, "식은 음식", "admin");
        aggregate(DAY.plusDays(1)); // 환불 2,850 차감 → 이월 2,850
        delivered(DAY.plusDays(2).atTime(12, 0));
        aggregate(DAY.plusDays(2));
        jdbc.update("DELETE FROM settlement_refunds");
        jdbc.update("DELETE FROM settlement_carryovers");
        afterClosing(DAY.plusDays(2));

        reconcile(DAY.plusDays(1));
        reconcile(DAY.plusDays(2));
        // 이전 날짜를 다시 대사해도 최근의 불일치가 "해결"로 바뀌지 않음
        reconcile(DAY);

        assertThat(mismatches(ReconciliationMismatchStatus.RESOLVED)).isEmpty();
        assertThat(mismatches(ReconciliationMismatchStatus.OPEN)).extracting(ReconciliationMismatchResponse::type)
                .containsExactlyInAnyOrder(ReconciliationMismatchType.REFUND_MISMATCH,
                        ReconciliationMismatchType.CARRYOVER_MISMATCH, ReconciliationMismatchType.REFUND_NOT_DEDUCTED);
    }

    @Test
    void 아직_집계가_끝나지_않은_날짜는_대사할_수_없다() {
        delivered(DAY.atTime(12, 0));
        clock.set(DAY.plusDays(1).atTime(1, 30));

        assertThatThrownBy(() -> adminReconciliationService.run(ReconciliationKind.SETTLEMENT, DAY, "admin"))
                .isInstanceOf(ApiException.class).hasMessageContaining("2026-11-04까지");
        assertThat(adminReconciliationService.run(ReconciliationKind.SETTLEMENT, DAY.minusDays(1), "admin").status())
                .isEqualTo(ReconciliationRunStatus.COMPLETED); // 토스 키가 없어도 정산 대사는 가능
    }
}
