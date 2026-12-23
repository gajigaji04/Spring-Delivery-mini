package com.sparta.springdeliverymini.service;

import com.sparta.springdeliverymini.TestAddresses;
import com.sparta.springdeliverymini.TestcontainersConfiguration;
import com.sparta.springdeliverymini.dto.OrderDetailResponse;
import com.sparta.springdeliverymini.dto.OrderRejectReasonResponse;
import com.sparta.springdeliverymini.entity.*;
import com.sparta.springdeliverymini.event.DeliveryEventMessage;
import com.sparta.springdeliverymini.exception.ApiException;
import com.sparta.springdeliverymini.exception.InvalidOrderStatusException;
import com.sparta.springdeliverymini.exception.InvalidRejectReasonException;
import com.sparta.springdeliverymini.repository.*;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

// 사장님 주문 거절을 실제 PostgreSQL로 검증 (V27) — 공통코드 조회, 결제 취소·이벤트의 원자성, 동시 요청
@SpringBootTest
@Import(TestcontainersConfiguration.class)
class OrderRejectIntegrationTest {

    @Autowired private OrderService orderService;
    @Autowired private NotificationService notificationService;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private Clock clock;
    @Autowired private UserRepository userRepository;
    @Autowired private StoreRepository storeRepository;
    @Autowired private MenuRepository menuRepository;
    @Autowired private OrderRepository orderRepository;
    @Autowired private PaymentRepository paymentRepository;

    private User customer;
    private Store store;
    private Menu menu;

    @BeforeEach
    void setUp() {
        customer = userRepository.save(new User("customer1", "encoded-password", Role.CUSTOMER));
        User owner = userRepository.save(new User("owner1", "encoded-password", Role.OWNER));
        userRepository.save(new User("owner2", "encoded-password", Role.OWNER));
        store = storeRepository.save(new Store("치킨집", owner));
        menu = menuRepository.save(new Menu("후라이드 치킨", 18000, "바삭한 치킨", store));
    }

    @AfterEach
    void tearDown() {
        jdbc.update("UPDATE common_codes SET enabled = true, name = '재료 소진' WHERE code = 'SOLD_OUT'");
        jdbc.update("DELETE FROM notifications");
        jdbc.update("DELETE FROM consumed_events");
        jdbc.update("DELETE FROM outbox_events");
        paymentRepository.deleteAllInBatch();
        orderRepository.deleteAllInBatch();
        menuRepository.deleteAllInBatch();
        storeRepository.deleteAllInBatch();
        userRepository.deleteAllInBatch();
    }

    @Test
    void 거절하면_결제가_전액_취소되고_고객이_사유를_볼_수_있다() {
        Long id = paidOrder();

        orderService.rejectOrder(id, "owner1", "SOLD_OUT", "닭이 떨어졌어요");

        OrderDetailResponse order = orderService.getOrder(id, "customer1");
        assertThat(order.status()).isEqualTo(OrderStatus.ORDER_CANCELLED);
        assertThat(order.rejection().reason()).isEqualTo("재료 소진");
        assertThat(order.rejection().detail()).isEqualTo("닭이 떨어졌어요");
        assertThat(order.payment().status()).isEqualTo(PaymentStatus.CANCELLED);
        assertThat(order.payment().amount()).isEqualTo(18000);
    }

    @Test
    void 거절_이벤트로_고객에게만_금액과_사유가_담긴_알림이_간다() {
        Long id = paidOrder();
        orderService.rejectOrder(id, "owner1", "SOLD_OUT", null);

        String payload = jdbc.queryForObject("SELECT payload FROM outbox_events WHERE event_type = 'ORDER_REJECTED'", String.class);
        notificationService.handle(objectMapper.readValue(payload, DeliveryEventMessage.class));

        assertThat(jdbc.queryForList("SELECT recipient_user_id FROM notifications", Long.class)).containsExactly(customer.getId());
        assertThat(jdbc.queryForObject("SELECT message FROM notifications", String.class))
                .isEqualTo("매장 사정으로 주문 #" + id + " 접수가 거절되어 결제 18,000원이 전액 취소되었습니다. 사유: 재료 소진");
    }

    @Test
    void 고객이_취소한_주문에는_거절_사유가_없다() {
        Long id = paidOrder();
        orderService.cancelOrder(id, "customer1");
        assertThat(orderService.getOrder(id, "customer1").rejection()).isNull();
    }

    @Test
    void 관리자가_숨긴_사유는_목록에서_빠지고_고를_수도_없다() {
        assertThat(orderService.getRejectReasons()).extracting(OrderRejectReasonResponse::code)
                .containsExactly("SOLD_OUT", "STORE_BUSY", "CLOSING_SOON", "OUT_OF_DELIVERY_AREA", "ETC");
        assertThat(orderService.getRejectReasons()).filteredOn(OrderRejectReasonResponse::detailRequired)
                .extracting(OrderRejectReasonResponse::code).containsExactly("ETC");
        Long id = paidOrder();
        jdbc.update("UPDATE common_codes SET enabled = false WHERE code = 'SOLD_OUT'");

        assertThat(orderService.getRejectReasons()).extracting(OrderRejectReasonResponse::code).doesNotContain("SOLD_OUT");
        for (String code : List.of("SOLD_OUT", "NOT_EXISTS")) {
            assertThatThrownBy(() -> orderService.rejectOrder(id, "owner1", code, null))
                    .isInstanceOf(InvalidRejectReasonException.class);
        }
        assertUnchanged(id);
    }

    @Test
    void 공통코드_이름을_나중에_바꿔도_거절_당시의_사유가_남는다() {
        Long id = paidOrder();
        orderService.rejectOrder(id, "owner1", "SOLD_OUT", null);
        jdbc.update("UPDATE common_codes SET name = '품절' WHERE code = 'SOLD_OUT'");

        assertThat(orderService.getOrder(id, "customer1").rejection().reason()).isEqualTo("재료 소진");
    }

    @Test
    void 기타인데_설명이_없거나_다른_사장님이거나_결제_기록이_없으면_아무것도_바뀌지_않는다() {
        Long id = paidOrder();
        assertThatThrownBy(() -> orderService.rejectOrder(id, "owner1", "ETC", " "))
                .isInstanceOf(InvalidRejectReasonException.class);
        assertThatThrownBy(() -> orderService.rejectOrder(id, "owner2", "SOLD_OUT", null)).isInstanceOf(ApiException.class);
        assertThatThrownBy(() -> orderService.rejectOrder(id, "customer1", "SOLD_OUT", null)).isInstanceOf(ApiException.class);
        assertUnchanged(id);

        // 결제 취소를 할 수 없으면 거절도 롤백 — 환불 없이 주문만 거절되는 일이 없어야 함
        jdbc.update("DELETE FROM payments");
        assertThatThrownBy(() -> orderService.rejectOrder(id, "owner1", "SOLD_OUT", null))
                .isInstanceOf(IllegalStateException.class);
        assertThat(orderRepository.findById(id).orElseThrow().getStatus()).isEqualTo(OrderStatus.PAYMENT_COMPLETED);
    }

    @Test
    void 결제_전_주문과_이미_수락한_주문은_거절할_수_없다() {
        Long unpaid = order().getId();
        assertThatThrownBy(() -> orderService.rejectOrder(unpaid, "owner1", "SOLD_OUT", null))
                .isInstanceOf(InvalidOrderStatusException.class);

        Long accepted = paidOrder();
        orderService.statusOrder(accepted, "owner1", OrderStatus.ORDER_ACCEPTED);
        assertThatThrownBy(() -> orderService.rejectOrder(accepted, "owner1", "SOLD_OUT", null))
                .isInstanceOf(InvalidOrderStatusException.class);
        assertThat(paymentRepository.findByOrderId(accepted).orElseThrow().getStatus()).isEqualTo(PaymentStatus.COMPLETED);
    }

    @RepeatedTest(5)
    void 거절_수락_고객_취소가_동시에_와도_하나만_성공하고_주문과_결제가_맞는다() throws Exception {
        Long id = paidOrder();
        List<Callable<Void>> actions = List.of(
                () -> { orderService.rejectOrder(id, "owner1", "SOLD_OUT", null); return null; },
                () -> { orderService.rejectOrder(id, "owner1", "STORE_BUSY", null); return null; },
                () -> { orderService.statusOrder(id, "owner1", OrderStatus.ORDER_ACCEPTED); return null; },
                () -> { orderService.cancelOrder(id, "customer1"); return null; });

        CountDownLatch start = new CountDownLatch(1);
        int succeeded = 0;
        try (ExecutorService pool = Executors.newFixedThreadPool(actions.size())) {
            List<Future<Void>> futures = actions.stream().map(a -> pool.submit(() -> {
                start.await();
                return a.call();
            })).toList();
            start.countDown();
            for (Future<Void> future : futures) {
                try {
                    future.get();
                    succeeded++;
                } catch (java.util.concurrent.ExecutionException e) {
                    assertThat(e.getCause()).isInstanceOf(InvalidOrderStatusException.class);
                }
            }
        }

        assertThat(succeeded).isEqualTo(1);
        Order order = orderRepository.findById(id).orElseThrow();
        PaymentStatus payment = paymentRepository.findByOrderId(id).orElseThrow().getStatus();
        assertThat(payment).isEqualTo(order.getStatus() == OrderStatus.ORDER_ACCEPTED
                ? PaymentStatus.COMPLETED : PaymentStatus.CANCELLED);
        // 알림도 이긴 요청의 것만 — 거절이면 거절 1건, 고객 취소면 취소 1건, 수락이면 없음
        boolean rejected = order.getRejection() != null;
        assertThat(eventCount()).isEqualTo(rejected ? 1 : 0);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM outbox_events WHERE event_type = 'ORDER_CANCELLED'", Integer.class))
                .isEqualTo(order.getStatus() == OrderStatus.ORDER_CANCELLED && !rejected ? 1 : 0);
    }

    private void assertUnchanged(Long id) {
        assertThat(orderRepository.findById(id).orElseThrow().getStatus()).isEqualTo(OrderStatus.PAYMENT_COMPLETED);
        assertThat(paymentRepository.findByOrderId(id).orElseThrow().getStatus()).isEqualTo(PaymentStatus.COMPLETED);
        assertThat(eventCount()).isZero();
    }

    private int eventCount() {
        return jdbc.queryForObject("SELECT count(*) FROM outbox_events WHERE event_type = 'ORDER_REJECTED'", Integer.class);
    }

    private Order order() {
        Order order = new Order(customer, store, TestAddresses.seoul(), OrderStatus.ORDER_REQUEST);
        order.addItem(menu, 1);
        return orderRepository.save(order);
    }

    private Long paidOrder() {
        Order order = order();
        order.pay();
        orderRepository.save(order);
        paymentRepository.save(new Payment(order, order.getTotalPrice(), new BigDecimal("0.05"), PaymentMethod.CARD,
                LocalDateTime.now(clock)));
        return order.getId();
    }
}
