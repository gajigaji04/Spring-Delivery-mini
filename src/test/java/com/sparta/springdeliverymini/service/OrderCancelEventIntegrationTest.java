package com.sparta.springdeliverymini.service;

import com.sparta.springdeliverymini.TestAddresses;
import com.sparta.springdeliverymini.TestcontainersConfiguration;
import com.sparta.springdeliverymini.entity.*;
import com.sparta.springdeliverymini.event.DeliveryEventMessage;
import com.sparta.springdeliverymini.exception.InvalidOrderStatusException;
import com.sparta.springdeliverymini.repository.*;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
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

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

// 고객 주문 취소 → 사장님 알림을 실제 PostgreSQL로 검증 (V31)
@SpringBootTest
@Import(TestcontainersConfiguration.class)
class OrderCancelEventIntegrationTest {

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
    private User owner;
    private Store store;
    private Menu menu;

    @BeforeEach
    void setUp() {
        customer = userRepository.save(new User("customer1", "encoded-password", Role.CUSTOMER));
        owner = userRepository.save(new User("owner1", "encoded-password", Role.OWNER));
        store = storeRepository.save(new Store("치킨집", owner));
        menu = menuRepository.save(new Menu("후라이드 치킨", 18000, "바삭한 치킨", store));
    }

    @AfterEach
    void tearDown() {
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
    void 결제한_주문을_취소하면_사장님에게만_취소_알림이_간다() {
        Long id = paidOrder();
        orderService.cancelOrder(id, "customer1");

        assertThat(events()).hasSize(1);
        DeliveryEventMessage event = objectMapper.readValue(events().getFirst(), DeliveryEventMessage.class);
        assertThat(event.eventType()).isEqualTo(OutboxEventType.ORDER_CANCELLED);
        assertThat(event.storeId()).isEqualTo(store.getId());
        notificationService.handle(event);

        assertThat(jdbc.queryForList("SELECT recipient_user_id FROM notifications", Long.class)).containsExactly(owner.getId());
        assertThat(jdbc.queryForObject("SELECT message FROM notifications", String.class))
                .isEqualTo("고객이 주문을 취소해 #" + id + " 결제 18,000원이 전액 취소되었습니다.");
    }

    @Test
    void 결제_전_주문을_취소하면_사장님이_할_일이_없어_알리지_않는다() {
        Long id = orderRepository.save(newOrder()).getId();
        orderService.cancelOrder(id, "customer1");

        assertThat(statusOf(id)).isEqualTo(OrderStatus.ORDER_CANCELLED);
        assertThat(events()).isEmpty();
    }

    @Test
    void 취소하지_못하면_알림도_없다() {
        Long accepted = paidOrder();
        orderService.statusOrder(accepted, "owner1", OrderStatus.ORDER_ACCEPTED);
        assertThatThrownBy(() -> orderService.cancelOrder(accepted, "customer1"))
                .isInstanceOf(InvalidOrderStatusException.class);

        Long cancelled = paidOrder();
        orderService.cancelOrder(cancelled, "customer1");
        assertThatThrownBy(() -> orderService.cancelOrder(cancelled, "customer1"))
                .isInstanceOf(InvalidOrderStatusException.class);

        assertThat(events()).hasSize(1); // 처음 성공한 취소 1건만
    }

    @Test
    void 이벤트를_저장하지_못하면_주문과_결제_취소도_되돌린다() {
        Long id = paidOrder();
        // 이 테스트에서만 이벤트 저장을 막음 → 취소는 됐는데 사장님이 모르는 상태가 없어야 함
        jdbc.execute("ALTER TABLE outbox_events ADD CONSTRAINT test_block CHECK (event_type <> 'ORDER_CANCELLED')");
        try {
            assertThatThrownBy(() -> orderService.cancelOrder(id, "customer1"))
                    .isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
        } finally {
            jdbc.execute("ALTER TABLE outbox_events DROP CONSTRAINT test_block");
        }

        assertThat(statusOf(id)).isEqualTo(OrderStatus.PAYMENT_COMPLETED);
        assertThat(paymentRepository.findByOrderId(id).orElseThrow().getStatus()).isEqualTo(PaymentStatus.COMPLETED);
    }

    private List<String> events() {
        return jdbc.queryForList("SELECT payload FROM outbox_events", String.class);
    }

    private OrderStatus statusOf(Long id) {
        return orderRepository.findById(id).orElseThrow().getStatus();
    }

    private Order newOrder() {
        Order order = new Order(customer, store, TestAddresses.seoul(), OrderStatus.ORDER_REQUEST);
        order.addItem(menu, 1);
        return order;
    }

    private Long paidOrder() {
        Order order = newOrder();
        order.pay();
        orderRepository.save(order);
        paymentRepository.save(new Payment(order, order.getTotalPrice(), new BigDecimal("0.05"), PaymentMethod.CARD,
                LocalDateTime.now(clock)));
        return order.getId();
    }
}
