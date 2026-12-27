package com.sparta.springdeliverymini.service;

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
import org.springframework.test.web.servlet.ResultActions;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

// 토스 부분 취소 호출은 TossPaymentIntegrationTest에서 확인한다
@SpringBootTest
@AutoConfigureMockMvc
@Import({TestcontainersConfiguration.class, SettlementIntegrationTest.MutableClockConfig.class})
class PartialRefundIntegrationTest {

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
        // 참조하는 쪽부터 지운다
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

    @Test
    void 부분_환불은_환불한_날_이후_정산에서_환불_1건씩_차감된다() {
        Long paymentId = delivered(LocalDateTime.of(2026, 11, 5, 12, 0));
        aggregate(LocalDate.of(2026, 11, 5)); // 판매 10,000, 지급 9,500

        clock.set(LocalDateTime.of(2026, 11, 6, 10, 0));
        adminPaymentService.partialRefund(paymentId, 3000, "음료 누락", "admin");
        clock.set(LocalDateTime.of(2026, 11, 7, 10, 0));
        adminPaymentService.partialRefund(paymentId, 2000, "식은 음식", "admin");
        aggregate(LocalDate.of(2026, 11, 6));
        aggregate(LocalDate.of(2026, 11, 7));

        // 이미 만든 정산은 바뀌지 않는다
        assertThat(settlement(LocalDate.of(2026, 11, 5)).getSettlementAmount()).isEqualTo(9500);
        // 환불 3,000에서 수수료 150을 뺀 2,850을 차감한다. 판매가 없어 모두 이월한다
        Settlement nov6 = settlement(LocalDate.of(2026, 11, 6));
        assertThat(nov6.getRefundCount()).isEqualTo(1);
        assertThat(nov6.getRefundAmount()).isEqualTo(3000);
        assertThat(nov6.getRefundFee()).isEqualTo(150);
        assertThat(nov6.getCarriedOutAmount()).isEqualTo(2850);
        // 환불 2,000에서 수수료 100을 뺀 1,900에 이월 2,850을 더한다
        Settlement nov7 = settlement(LocalDate.of(2026, 11, 7));
        assertThat(nov7.getRefundAmount()).isEqualTo(2000);
        assertThat(nov7.getCarriedInAmount()).isEqualTo(2850);
        assertThat(nov7.getCarriedOutAmount()).isEqualTo(4750);

        Payment payment = paymentRepository.findById(paymentId).orElseThrow();
        assertThat(payment.getStatus()).isEqualTo(PaymentStatus.PARTIALLY_REFUNDED);
        assertThat(payment.getRefundedAmount()).isEqualTo(5000);
        // 원래 결제 기록은 바뀌지 않는다
        assertThat(payment.getAmount()).isEqualTo(PRICE);
        assertThat(payment.getSettlementAmount()).isEqualTo(9500);
    }

    // 부분 환불된 결제를 판매에서 빼면 환불만 차감돼 매장이 받을 돈이 줄어든다
    @Test
    void 배달완료_당일에_부분_환불해도_판매는_그대로_정산되고_환불만_차감된다() {
        Long paymentId = delivered(LocalDateTime.of(2026, 11, 5, 12, 0));
        clock.set(LocalDateTime.of(2026, 11, 5, 15, 0));
        adminPaymentService.partialRefund(paymentId, 2000, "음료 누락", "admin");
        aggregate(LocalDate.of(2026, 11, 5));

        Settlement settlement = settlement(LocalDate.of(2026, 11, 5));
        assertThat(settlement.getPaymentCount()).isEqualTo(1);
        assertThat(settlement.getTotalAmount()).isEqualTo(10000);
        assertThat(settlement.getSettlementAmount()).isEqualTo(9500 - 1900);
        assertThat(settlement.getCarriedOutAmount()).isZero();
    }

    @Test
    void 부분_환불을_모두_합쳐_전액이_되면_REFUNDED이고_차감_합계는_전액_환불과_같다() {
        Long paymentId = delivered(LocalDateTime.of(2026, 11, 5, 12, 0));
        clock.set(LocalDateTime.of(2026, 11, 6, 10, 0));

        adminPaymentService.partialRefund(paymentId, 3333, "1차", "admin");
        adminPaymentService.partialRefund(paymentId, 3333, "2차", "admin");
        adminPaymentService.refund(paymentId, "admin"); // 남은 3,334원
        aggregate(LocalDate.of(2026, 11, 6));

        // 처리한 관리자가 남는다
        Long adminId = userRepository.findByUsername("admin").orElseThrow().getId();
        assertThat(paymentRefundRepository.findAll()).hasSize(3)
                .allSatisfy(refund -> assertThat(refund.getRefundedBy().getId()).isEqualTo(adminId));
        Settlement nov6 = settlement(LocalDate.of(2026, 11, 6));
        assertThat(nov6.getRefundCount()).isEqualTo(3);
        assertThat(nov6.getRefundAmount()).isEqualTo(PRICE);
        assertThat(nov6.getRefundFee()).isEqualTo(500);
        assertThat(nov6.getRefundSettlementAmount()).isEqualTo(9500);
        Payment payment = paymentRepository.findById(paymentId).orElseThrow();
        assertThat(payment.getStatus()).isEqualTo(PaymentStatus.REFUNDED);
        assertThat(payment.getRefundedAt()).isEqualTo(LocalDateTime.of(2026, 11, 6, 10, 0));
    }

    @Test
    void 같은_결제에_부분_환불이_동시에_들어와도_남은_금액을_넘지_않는다() throws Exception {
        Long paymentId = delivered(LocalDateTime.of(2026, 11, 5, 12, 0));
        clock.set(LocalDateTime.of(2026, 11, 6, 10, 0));
        int threads = 8; // 3,000원씩 8건 중 3건만 성공하고 나머지는 남은 금액을 넘어 400

        ExecutorService executor = Executors.newFixedThreadPool(threads);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<?>> futures = new ArrayList<>();
        for (int i = 0; i < threads; i++) {
            futures.add(executor.submit(() -> {
                start.await();
                return adminPaymentService.partialRefund(paymentId, 3000, "동시", "admin");
            }));
        }
        start.countDown();
        int success = 0;
        int rejected = 0;
        for (Future<?> future : futures) {
            try {
                future.get(30, TimeUnit.SECONDS);
                success++;
            } catch (ExecutionException e) {
                assertThat(e.getCause()).isInstanceOf(ApiException.class);
                rejected++;
            }
        }
        executor.shutdown();

        assertThat(success).isEqualTo(3);
        assertThat(rejected).isEqualTo(5);
        assertThat(paymentRepository.findById(paymentId).orElseThrow().getRefundedAmount()).isEqualTo(9000);
        assertThat(jdbc.queryForObject("SELECT sum(amount) FROM payment_refunds WHERE payment_id = ?", Long.class, paymentId))
                .isEqualTo(9000);
    }

    @Test
    void 같은_키의_부분_환불이_동시에_여러_번_와도_한_번만_환불된다() throws Exception {
        Long paymentId = delivered(LocalDateTime.of(2026, 11, 5, 12, 0));
        clock.set(LocalDateTime.of(2026, 11, 6, 10, 0));
        int threads = 5; // 남은 금액이 충분해 키가 없으면 3건이 환불된다

        ExecutorService executor = Executors.newFixedThreadPool(threads);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<AdminPaymentService.RefundResult>> futures = new ArrayList<>();
        for (int i = 0; i < threads; i++) {
            futures.add(executor.submit(() -> {
                start.await();
                return adminPaymentService.partialRefund(paymentId, 3000, "음료 누락", "admin", "refund-key-1");
            }));
        }
        start.countDown();
        List<AdminPaymentService.RefundResult> results = new ArrayList<>();
        for (Future<AdminPaymentService.RefundResult> future : futures) {
            results.add(future.get(30, TimeUnit.SECONDS));
        }
        executor.shutdown();

        assertThat(results).filteredOn(result -> !result.replayed()).hasSize(1);
        assertThat(results).extracting(result -> result.refund().refundId()).containsOnly(results.get(0).refund().refundId());
        assertThat(paymentRepository.findById(paymentId).orElseThrow().getRefundedAmount()).isEqualTo(3000);
        assertThat(paymentRefundRepository.findAllByPaymentIdOrderByIdAsc(paymentId)).hasSize(1);
    }

    @Test
    void 같은_키를_다시_보내면_처음_환불을_돌려주고_내용이_다르면_422() throws Exception {
        Long paymentId = delivered(LocalDateTime.of(2026, 11, 5, 12, 0));
        clock.set(LocalDateTime.of(2026, 11, 6, 10, 0));
        String all = "{\"amount\": 10000, \"reason\": \"음식 바뀜\"}";

        refund(paymentId, "key-1", all).andExpect(status().isCreated())
                .andExpect(header().doesNotExist("Idempotent-Replayed"));
        // 전액이 환불돼 남은 금액이 없어도 재시도는 성공한다
        refund(paymentId, "key-1", all).andExpect(status().isCreated())
                .andExpect(header().string("Idempotent-Replayed", "true"))
                .andExpect(jsonPath("$.amount").value(10000))
                .andExpect(jsonPath("$.paymentStatus").value("REFUNDED"));
        refund(paymentId, "key-1", "{\"amount\": 5000, \"reason\": \"음식 바뀜\"}")
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("IDEMPOTENCY_KEY_REUSED"));
        refund(paymentId, "잘못된 키", all).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_IDEMPOTENCY_KEY"));

        assertThat(paymentRefundRepository.findAllByPaymentIdOrderByIdAsc(paymentId)).hasSize(1);
    }

    @Test
    void 키는_결제별로_구분하고_키가_없으면_매번_새로_환불한다() {
        Long first = delivered(LocalDateTime.of(2026, 11, 5, 12, 0));
        Long second = delivered(LocalDateTime.of(2026, 11, 5, 13, 0));
        clock.set(LocalDateTime.of(2026, 11, 6, 10, 0));

        adminPaymentService.partialRefund(first, 1000, "누락", "admin", "same-key");
        assertThat(adminPaymentService.partialRefund(second, 1000, "누락", "admin", "same-key").replayed()).isFalse();
        adminPaymentService.partialRefund(first, 1000, "누락", "admin");
        adminPaymentService.partialRefund(first, 1000, "누락", "admin");

        assertThat(paymentRepository.findById(first).orElseThrow().getRefundedAmount()).isEqualTo(3000);
        assertThat(paymentRepository.findById(second).orElseThrow().getRefundedAmount()).isEqualTo(1000);
    }

    @Test
    void 결제_목록은_최근_결제부터_보여_주고_환불할_수_있는_금액을_알려_준다() throws Exception {
        Long delivered = delivered(LocalDateTime.of(2026, 11, 5, 12, 0));
        clock.set(LocalDateTime.of(2026, 11, 6, 10, 0));
        adminPaymentService.partialRefund(delivered, 4000, "음료 누락", "admin");
        OrderResponse waiting = orderService.createOrder(new OrderCreateRequest(
                List.of(new OrderItemRequest(menu.id(), 1)), "06236", "서울 강남구 테헤란로 152", "101호"), "customer1");
        Long paid = paymentService.pay(new PaymentRequest(waiting.id(), "CARD"), "customer1").id();

        payments("?size=1").andExpect(status().isOk())
                .andExpect(header().string("X-Has-Next", "true"))
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].id").value(paid))
                .andExpect(jsonPath("$[0].refundableAmount").value(0)); // 배달 전
        payments("?status=PARTIALLY_REFUNDED").andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].id").value(delivered))
                .andExpect(jsonPath("$[0].storeName").value("치킨집"))
                .andExpect(jsonPath("$[0].refundedAmount").value(4000))
                .andExpect(jsonPath("$[0].refundableAmount").value(6000))
                .andExpect(jsonPath("$[0].gatewayPayment").value(false));
        payments("?status=UNKNOWN").andExpect(status().isBadRequest());
    }

    private ResultActions refund(Long paymentId, String key, String body) throws Exception {
        return mockMvc.perform(post("/api/admin/payments/" + paymentId + "/refunds")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + jwtProvider.createToken("admin", Role.ADMIN))
                .header("Idempotency-Key", key)
                .contentType(MediaType.APPLICATION_JSON)
                .content(body));
    }

    private ResultActions payments(String query) throws Exception {
        return mockMvc.perform(get("/api/admin/payments" + query)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + jwtProvider.createToken("admin", Role.ADMIN)));
    }

    @Test
    void 부분_환불_API는_201과_환불_내역을_돌려주고_남은_금액을_넘으면_400() throws Exception {
        Long paymentId = delivered(LocalDateTime.of(2026, 11, 5, 12, 0));
        clock.set(LocalDateTime.of(2026, 11, 6, 10, 0));
        String admin = "Bearer " + jwtProvider.createToken("admin", Role.ADMIN);

        mockMvc.perform(post("/api/admin/payments/" + paymentId + "/refunds")
                        .header(HttpHeaders.AUTHORIZATION, admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"amount\": 4000, \"reason\": \"음료 누락\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.amount").value(4000))
                .andExpect(jsonPath("$.feeAmount").value(200))
                .andExpect(jsonPath("$.paymentStatus").value("PARTIALLY_REFUNDED"))
                .andExpect(jsonPath("$.refundableAmount").value(6000));

        mockMvc.perform(post("/api/admin/payments/" + paymentId + "/refunds")
                        .header(HttpHeaders.AUTHORIZATION, admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"amount\": 6001}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_REFUND_AMOUNT"));

        mockMvc.perform(post("/api/admin/payments/" + paymentId + "/refunds")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + jwtProvider.createToken("owner1", Role.OWNER))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"amount\": 100}"))
                .andExpect(status().isForbidden());
    }
}
