package com.sparta.springdeliverymini.service;

import com.sparta.springdeliverymini.TestcontainersConfiguration;
import com.sparta.springdeliverymini.dto.*;
import com.sparta.springdeliverymini.entity.OrderStatus;
import com.sparta.springdeliverymini.entity.Role;
import com.sparta.springdeliverymini.entity.User;
import com.sparta.springdeliverymini.jwt.JwtProvider;
import com.sparta.springdeliverymini.repository.*;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

// 권한과 함께 환불된 결제도 현재 상태로 보이는지 확인한다
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class PaymentQueryIntegrationTest {

    private static final long PRICE = 10000;

    @Autowired private MockMvc mockMvc;
    @Autowired private JwtProvider jwtProvider;
    @Autowired private JdbcTemplate jdbcTemplate;

    @Autowired private StoreService storeService;
    @Autowired private MenuService menuService;
    @Autowired private OrderService orderService;
    @Autowired private PaymentService paymentService;
    @Autowired private AdminPaymentService adminPaymentService;

    @Autowired private UserRepository userRepository;
    @Autowired private StoreRepository storeRepository;
    @Autowired private MenuRepository menuRepository;
    @Autowired private OrderRepository orderRepository;
    @Autowired private PaymentRepository paymentRepository;
    @Autowired private PaymentRefundRepository paymentRefundRepository;

    private MenuResponse menu;

    @BeforeEach
    void setUp() {
        userRepository.save(new User("admin", "encoded-password", Role.ADMIN));
        userRepository.save(new User("owner1", "encoded-password", Role.OWNER));
        userRepository.save(new User("customer1", "encoded-password", Role.CUSTOMER));
        userRepository.save(new User("customer2", "encoded-password", Role.CUSTOMER));
        StoreResponse store = storeService.createStore(new StoreCreateRequest("치킨집"), "owner1");
        menu = menuService.createMenu(new MenuCreateRequest(store.id(), "치킨", PRICE, null), "owner1");
    }

    @AfterEach
    void tearDown() {
        // 참조하는 쪽부터 지운다
        paymentRefundRepository.deleteAllInBatch(); // payments를 참조한다
        paymentRepository.deleteAllInBatch();
        orderRepository.deleteAllInBatch();
        menuRepository.deleteAllInBatch();
        storeRepository.deleteAllInBatch();
        userRepository.deleteAllInBatch();
    }

    private PaymentResponse pay(String username) {
        OrderResponse order = orderService.createOrder(
                new OrderCreateRequest(List.of(new OrderItemRequest(menu.id(), 1)), "06236", "서울 강남구 테헤란로 152", "101호"), username);
        return paymentService.pay(new PaymentRequest(order.id(), "CARD"), username);
    }

    private String bearer(String username, Role role) {
        return "Bearer " + jwtProvider.createToken(username, role);
    }

    @Test
    void 본인_결제를_조회하면_결제_정보를_돌려준다() throws Exception {
        PaymentResponse payment = pay("customer1");

        mockMvc.perform(get("/api/payments/{id}", payment.id())
                        .header(HttpHeaders.AUTHORIZATION, bearer("customer1", Role.CUSTOMER)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(payment.id()))
                .andExpect(jsonPath("$.orderId").value(payment.orderId()))
                .andExpect(jsonPath("$.amount").value(PRICE))
                .andExpect(jsonPath("$.paymentMethod").value("CARD"))
                .andExpect(jsonPath("$.orderStatus").value("PAYMENT_COMPLETED"))
                .andExpect(jsonPath("$.status").value("COMPLETED"))
                .andExpect(jsonPath("$.cancelledAt").doesNotExist())
                .andExpect(jsonPath("$.refundedAt").doesNotExist());
    }

    @Test
    void 환불된_결제는_결제_직후가_아닌_현재_상태를_돌려준다() throws Exception {
        PaymentResponse payment = pay("customer1");
        orderService.statusOrder(payment.orderId(), "owner1", OrderStatus.ORDER_ACCEPTED);
        orderService.statusOrder(payment.orderId(), "owner1", OrderStatus.COOKING);
        orderService.statusOrder(payment.orderId(), "owner1", OrderStatus.DELIVERING);
        orderService.statusOrder(payment.orderId(), "owner1", OrderStatus.DELIVERY_COMPLETED);
        adminPaymentService.refund(payment.id(), "admin");

        mockMvc.perform(get("/api/payments/{id}", payment.id())
                        .header(HttpHeaders.AUTHORIZATION, bearer("customer1", Role.CUSTOMER)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("REFUNDED"))
                .andExpect(jsonPath("$.orderStatus").value("DELIVERY_COMPLETED"))
                .andExpect(jsonPath("$.refundedAt").isNotEmpty());
    }

    @Test
    void 다른_CUSTOMER의_결제를_조회하면_403() throws Exception {
        PaymentResponse payment = pay("customer1");

        mockMvc.perform(get("/api/payments/{id}", payment.id())
                        .header(HttpHeaders.AUTHORIZATION, bearer("customer2", Role.CUSTOMER)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.message").value("본인의 결제만 조회할 수 있습니다."));
    }

    @Test
    void 없는_결제를_조회하면_404() throws Exception {
        mockMvc.perform(get("/api/payments/{id}", Long.MAX_VALUE)
                        .header(HttpHeaders.AUTHORIZATION, bearer("customer1", Role.CUSTOMER)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("결제 내역이 없습니다."));
    }

    @Test
    void OWNER는_본인_매장_주문의_결제도_조회할_수_없다() throws Exception {
        PaymentResponse payment = pay("customer1");

        mockMvc.perform(get("/api/payments/{id}", payment.id())
                        .header(HttpHeaders.AUTHORIZATION, bearer("owner1", Role.OWNER)))
                .andExpect(status().isForbidden());
    }

    @Test
    void 내_결제_목록은_본인_결제만_최신순으로_돌려준다() throws Exception {
        PaymentResponse first = pay("customer1");
        pay("customer2");
        PaymentResponse second = pay("customer1");

        mockMvc.perform(get("/api/payments")
                        .header(HttpHeaders.AUTHORIZATION, bearer("customer1", Role.CUSTOMER)))
                .andExpect(status().isOk())
                .andExpect(header().string("X-Has-Next", "false"))
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].id").value(second.id()))
                .andExpect(jsonPath("$[1].id").value(first.id()))
                .andExpect(jsonPath("$[0].orderStatus").value("PAYMENT_COMPLETED"));
    }

    @Test
    void 나중에_저장된_지난_결제는_결제_시각에_맞춰_뒤에_나온다() throws Exception {
        PaymentResponse recent = pay("customer1");
        PaymentResponse old = pay("customer1");
        jdbcTemplate.update("UPDATE payments SET paid_at = paid_at - INTERVAL '3 days' WHERE id = ?", old.id());

        mockMvc.perform(get("/api/payments")
                        .header(HttpHeaders.AUTHORIZATION, bearer("customer1", Role.CUSTOMER)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id").value(recent.id()))
                .andExpect(jsonPath("$[1].id").value(old.id()));
    }

    @Test
    void 결제_시각이_같으면_나중_결제가_먼저_나온다() throws Exception {
        PaymentResponse first = pay("customer1");
        PaymentResponse second = pay("customer1");
        jdbcTemplate.update("UPDATE payments SET paid_at = '2026-12-28 12:00:00'");

        mockMvc.perform(get("/api/payments")
                        .header(HttpHeaders.AUTHORIZATION, bearer("customer1", Role.CUSTOMER)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id").value(second.id()))
                .andExpect(jsonPath("$[1].id").value(first.id()));
    }

    @Test
    void 내_결제_목록은_페이지_단위로_나뉜다() throws Exception {
        PaymentResponse oldest = pay("customer1");
        pay("customer1");
        pay("customer1");

        mockMvc.perform(get("/api/payments").param("page", "0").param("size", "2")
                        .header(HttpHeaders.AUTHORIZATION, bearer("customer1", Role.CUSTOMER)))
                .andExpect(status().isOk())
                .andExpect(header().string("X-Has-Next", "true"))
                .andExpect(jsonPath("$.length()").value(2));

        mockMvc.perform(get("/api/payments").param("page", "1").param("size", "2")
                        .header(HttpHeaders.AUTHORIZATION, bearer("customer1", Role.CUSTOMER)))
                .andExpect(status().isOk())
                .andExpect(header().string("X-Has-Next", "false"))
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].id").value(oldest.id()));
    }

    @Test
    void 결제가_없으면_빈_배열() throws Exception {
        mockMvc.perform(get("/api/payments")
                        .header(HttpHeaders.AUTHORIZATION, bearer("customer1", Role.CUSTOMER)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(0));
    }

    @Test
    void 내_결제_목록의_size가_범위를_벗어나면_400() throws Exception {
        mockMvc.perform(get("/api/payments").param("size", "101")
                        .header(HttpHeaders.AUTHORIZATION, bearer("customer1", Role.CUSTOMER)))
                .andExpect(status().isBadRequest());
    }

    @Test
    void OWNER는_결제_목록을_조회할_수_없다() throws Exception {
        mockMvc.perform(get("/api/payments")
                        .header(HttpHeaders.AUTHORIZATION, bearer("owner1", Role.OWNER)))
                .andExpect(status().isForbidden());
    }

    @Test
    void 토큰은_CUSTOMER여도_DB의_역할이_OWNER면_403() throws Exception {
        mockMvc.perform(get("/api/payments")
                        .header(HttpHeaders.AUTHORIZATION, bearer("owner1", Role.CUSTOMER)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.message").value("CUSTOMER만 결제를 조회할 수 있습니다."));
    }
}
