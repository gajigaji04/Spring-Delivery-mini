package com.sparta.springdeliverymini.config;

import com.sparta.springdeliverymini.TestcontainersConfiguration;
import com.sparta.springdeliverymini.dto.*;
import com.sparta.springdeliverymini.entity.*;
import com.sparta.springdeliverymini.event.DirectOutboxSender;
import com.sparta.springdeliverymini.event.OutboxPublisher;
import com.sparta.springdeliverymini.event.OutboxPublisher.PublishResult;
import com.sparta.springdeliverymini.event.OutboxSender;
import com.sparta.springdeliverymini.repository.*;
import com.sparta.springdeliverymini.service.MenuService;
import com.sparta.springdeliverymini.service.OrderService;
import com.sparta.springdeliverymini.service.PaymentService;
import com.sparta.springdeliverymini.service.StoreService;
import io.micrometer.core.instrument.MeterRegistry;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.scheduling.config.CronTask;
import org.springframework.scheduling.config.ScheduledTaskHolder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.ServerSocket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

// 무료 배포 프로필로 띄워 Kafka 없이 이벤트가 처리되는지 확인한다.
// 실제 배포처럼 PORT 하나로 서비스와 관리 포트를 정한다. RANDOM_PORT는 서비스 포트만 바꾸므로 빈 포트를 골라 직접 넘긴다.
// KAFKA_BOOTSTRAP_SERVERS는 일부러 지정하지 않았다
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.DEFINED_PORT, properties = {
        "DB_URL=jdbc:postgresql://overridden-by-testcontainers/delivery",
        "DB_USERNAME=guard-check-only",
        "DB_PASSWORD=guard-check-only",
        "JWT_SECRET=guard-check-only",
        "REDIS_HOST=localhost",
        "CORS_ALLOWED_ORIGINS=https://app.example.com",
        "outbox.publisher.enabled=false"
})
@ActiveProfiles({"test", "prod", "prod-free"})
@Import(TestcontainersConfiguration.class)
class ProdFreeProfileIntegrationTest {

    private final HttpClient client = HttpClient.newHttpClient();

    @LocalServerPort private int serverPort;

    @DynamicPropertySource
    static void platformPort(DynamicPropertyRegistry registry) {
        try (ServerSocket socket = new ServerSocket(0)) {
            int port = socket.getLocalPort();
            registry.add("PORT", () -> port);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    @Autowired private List<OutboxSender> senders;
    @Autowired private List<ScheduledTaskHolder> scheduledTaskHolders;
    @Autowired private OutboxPublisher outboxPublisher;
    @Autowired private MeterRegistry meterRegistry;
    @Autowired private StoreService storeService;
    @Autowired private MenuService menuService;
    @Autowired private OrderService orderService;
    @Autowired private PaymentService paymentService;

    @Autowired private UserRepository userRepository;
    @Autowired private StoreRepository storeRepository;
    @Autowired private MenuRepository menuRepository;
    @Autowired private OrderRepository orderRepository;
    @Autowired private PaymentRepository paymentRepository;
    @Autowired private PaymentRefundRepository paymentRefundRepository;
    @Autowired private OutboxEventRepository outboxEventRepository;
    @Autowired private ConsumedEventRepository consumedEventRepository;
    @Autowired private NotificationRepository notificationRepository;

    private User customer;
    private User owner;
    private MenuResponse menu;

    @BeforeEach
    void setUp() {
        owner = userRepository.save(new User("owner1", "encoded-password", Role.OWNER));
        customer = userRepository.save(new User("customer1", "encoded-password", Role.CUSTOMER));
        StoreResponse store = storeService.createStore(new StoreCreateRequest("치킨집"), "owner1");
        menu = menuService.createMenu(new MenuCreateRequest(store.id(), "치킨", 10000L, null), "owner1");
    }

    @AfterEach
    void tearDown() {
        // 참조하는 쪽부터 지운다
        notificationRepository.deleteAllInBatch();
        consumedEventRepository.deleteAllInBatch();
        outboxEventRepository.deleteAllInBatch();
        paymentRefundRepository.deleteAllInBatch();
        paymentRepository.deleteAllInBatch();
        orderRepository.deleteAllInBatch();
        menuRepository.deleteAllInBatch();
        storeRepository.deleteAllInBatch();
        userRepository.deleteAllInBatch();
    }

    private HttpResponse<String> get(String path) throws Exception {
        return client.send(HttpRequest.newBuilder(URI.create("http://localhost:" + serverPort + path)).build(),
                HttpResponse.BodyHandlers.ofString());
    }

    private void pay() {
        OrderResponse order = orderService.createOrder(new OrderCreateRequest(
                List.of(new OrderItemRequest(menu.id(), 1)), "06236", "서울 강남구 테헤란로 152", "101호"), "customer1");
        paymentService.pay(new PaymentRequest(order.id(), "CARD"), "customer1");
    }

    @Test
    void Kafka_없이_기동하고_전달_방법은_direct_하나뿐이다() {
        assertThat(senders).singleElement().isInstanceOf(DirectOutboxSender.class);
    }

    @Test
    void 결제_이벤트가_Kafka_없이_알림으로_저장되고_다시_발행해도_중복되지_않는다() {
        pay();

        PublishResult first = outboxPublisher.publishPending();

        assertThat(first).isEqualTo(new PublishResult(1, 0, 0));
        assertThat(outboxEventRepository.findAll()).singleElement()
                .extracting(OutboxEvent::getStatus).isEqualTo(OutboxEventStatus.PUBLISHED);
        // Kafka를 쓸 때와 같이 고객과 사장님에게 하나씩 간다
        assertThat(notificationRepository.findAll()).extracting(Notification::getRecipientUserId)
                .containsExactlyInAnyOrder(customer.getId(), owner.getId());

        // 발행 결과를 기록하지 못해 같은 이벤트가 다시 와도 알림은 늘지 않는다
        OutboxEvent published = outboxEventRepository.findAll().getFirst();
        assertThat(senders.getFirst().send(published).join()).isEqualTo(false);
        assertThat(notificationRepository.count()).isEqualTo(2);
        // PUBLISHED는 다시 발행 대상이 아님
        assertThat(outboxPublisher.publishPending()).isEqualTo(new PublishResult(0, 0, 0));
    }

    @Test
    void Actuator는_서비스_포트에서_health만_상세_없이_제공한다() throws Exception {
        assertThat(serverPort).isNotZero();
        HttpResponse<String> health = get("/actuator/health");
        assertThat(health.statusCode()).isEqualTo(200);
        assertThat(health.body()).contains("\"status\":\"UP\"").doesNotContain("components");
        assertThat(get("/actuator/health/liveness").statusCode()).isEqualTo(200);
        assertThat(get("/actuator/prometheus").statusCode()).isEqualTo(404);
        assertThat(get("/api/stores").statusCode()).isEqualTo(200);
    }

    // 전역 지연 초기화를 쓰지 않으므로 @Scheduled 정산 작업이 기동 시 등록되어야 함 (docs/operations.md 9-3)
    @Test
    void 정산_스케줄러_작업이_기본_cron으로_등록된다() {
        List<CronTask> settlementTasks = scheduledTaskHolders.stream()
                .flatMap(holder -> holder.getScheduledTasks().stream())
                .map(scheduled -> scheduled.getTask())
                .filter(CronTask.class::isInstance)
                .map(CronTask.class::cast)
                .filter(task -> task.toString().contains("SettlementScheduler.aggregateDailySettlements"))
                .toList();

        assertThat(settlementTasks).singleElement()
                .extracting(CronTask::getExpression).isEqualTo("0 10 1 * * *");
    }

    @Test
    void 기동_직후_정산_집계가_한_번_실행된다() {
        await().atMost(Duration.ofSeconds(20)).untilAsserted(() -> assertThat(
                meterRegistry.get("settlement.scheduler.runs").tag("result", "executed").counter().count()).isEqualTo(1));
    }
}
