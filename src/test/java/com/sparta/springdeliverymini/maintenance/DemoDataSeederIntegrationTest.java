package com.sparta.springdeliverymini.maintenance;

import com.sparta.springdeliverymini.TestcontainersConfiguration;
import com.sparta.springdeliverymini.entity.Order;
import com.sparta.springdeliverymini.entity.OrderStatus;
import com.sparta.springdeliverymini.entity.OwnerApplicationStatus;
import com.sparta.springdeliverymini.entity.Payment;
import com.sparta.springdeliverymini.entity.Role;
import com.sparta.springdeliverymini.entity.Settlement;
import com.sparta.springdeliverymini.entity.SettlementStatus;
import com.sparta.springdeliverymini.entity.Store;
import com.sparta.springdeliverymini.entity.User;
import com.sparta.springdeliverymini.jwt.JwtProvider;
import com.sparta.springdeliverymini.repository.MenuRepository;
import com.sparta.springdeliverymini.repository.OrderRepository;
import com.sparta.springdeliverymini.repository.OutboxEventRepository;
import com.sparta.springdeliverymini.repository.OwnerApplicationRepository;
import com.sparta.springdeliverymini.repository.PaymentRepository;
import com.sparta.springdeliverymini.repository.RefreshTokenRepository;
import com.sparta.springdeliverymini.repository.SettlementAggregationFailureRepository;
import com.sparta.springdeliverymini.repository.SettlementRepository;
import com.sparta.springdeliverymini.repository.SettlementStatusHistoryRepository;
import com.sparta.springdeliverymini.repository.StoreRepository;
import com.sparta.springdeliverymini.repository.UserRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

// 관리자 비밀번호를 주지 않아 관리자는 체험 로그인으로만 들어온다
@SpringBootTest(properties = {"demo-data.enabled=true", "demo-data.password=demo-pass-123"})
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class DemoDataSeederIntegrationTest {

    @Autowired private DemoDataSeeder seeder;
    @Autowired private MockMvc mockMvc;
    @Autowired private JwtProvider jwtProvider;
    @Autowired private UserRepository userRepository;
    @Autowired private OwnerApplicationRepository ownerApplicationRepository;
    @Autowired private StoreRepository storeRepository;
    @Autowired private MenuRepository menuRepository;
    @Autowired private OrderRepository orderRepository;
    @Autowired private PaymentRepository paymentRepository;
    @Autowired private RefreshTokenRepository refreshTokenRepository;
    @Autowired private OutboxEventRepository outboxEventRepository;
    @Autowired private SettlementRepository settlementRepository;
    @Autowired private SettlementStatusHistoryRepository settlementStatusHistoryRepository;
    @Autowired private SettlementAggregationFailureRepository settlementAggregationFailureRepository;
    @Autowired private JdbcTemplate jdbcTemplate;
    @Autowired private Clock clock;

    // 기동 때 한 번 시드되지만 테스트마다 tearDown이 지우므로 다시 만듦 (멱등이라 첫 테스트에서는 그대로)
    @BeforeEach
    void seed() {
        seeder.run(null);
    }

    @AfterEach
    void tearDown() {
        // 참조하는 쪽부터 지운다
        settlementStatusHistoryRepository.deleteAllInBatch();
        settlementAggregationFailureRepository.deleteAllInBatch();
        settlementRepository.deleteAllInBatch();
        paymentRepository.deleteAllInBatch();
        orderRepository.deleteAllInBatch();
        menuRepository.deleteAllInBatch();
        storeRepository.deleteAllInBatch();
        ownerApplicationRepository.deleteAllInBatch();
        refreshTokenRepository.deleteAllInBatch();
        userRepository.deleteAllInBatch();
    }

    @Test
    void 기동_시_데모_회원_매장_메뉴_주문을_한_번만_만들고_공개_계정은_비밀번호를_바꿀_수_없다() throws Exception {
        // 기동할 때 이미 실행됐다
        seeder.run(null);

        User owner = userRepository.findByUsername("demoowner").orElseThrow();
        User admin = userRepository.findByUsername("demoadmin").orElseThrow();
        assertThat(owner.getRole()).isEqualTo(Role.OWNER);
        assertThat(admin.getRole()).isEqualTo(Role.ADMIN);
        assertThat(admin.hasPassword()).isFalse();
        // 1단계 사장님 승인(APPROVED) + 2단계 승인 대기 신청(REQUESTED)
        assertThat(ownerApplicationRepository.findAll()).extracting(a -> a.getStatus())
                .containsExactlyInAnyOrder(OwnerApplicationStatus.APPROVED, OwnerApplicationStatus.REQUESTED);
        assertThat(userRepository.findByUsername("demoapplicant").orElseThrow().hasPassword()).isFalse();
        assertThat(storeRepository.count()).isEqualTo(2);
        assertThat(menuRepository.count()).isEqualTo(6);
        // 오늘 주문 4건 + 지난 3일 × 3건(배달완료)
        assertThat(orderRepository.findAll()).extracting(Order::getStatus)
                .filteredOn(status -> status != OrderStatus.DELIVERY_COMPLETED)
                .containsExactlyInAnyOrder(OrderStatus.COOKING, OrderStatus.PAYMENT_COMPLETED, OrderStatus.ORDER_REQUEST);
        assertThat(orderRepository.count()).isEqualTo(13);
        // 오늘 결제 = 주문 총액(후라이드+콜라2, 떡볶이2+김밥, 양념), 수수료는 Payment 생성자가 계산
        assertThat(paymentRepository.findAll()).extracting(Payment::getAmount)
                .contains(23_000L, 14_000L, 19_000L).hasSize(12);
        assertThat(paymentRepository.findAll())
                .allSatisfy(p -> assertThat(p.getFeeAmount() + p.getSettlementAmount()).isEqualTo(p.getAmount()));
        assertThat(paymentRepository.findAll()).extracting(Payment::isGatewayPayment).containsOnly(false);
        // 지난 일이므로 결제 완료 알림을 만들지 않는다
        assertThat(outboxEventRepository.count()).isZero();

        // 매장마다 지급, 확정, 대기 정산이 하루씩 있다
        List<Settlement> settlements = settlementRepository.findAll();
        assertThat(settlements).hasSize(6);
        LocalDate first = settlements.stream().map(Settlement::getSettlementDate).min(LocalDate::compareTo).orElseThrow();
        assertThat(settlements).allSatisfy(settlement -> assertThat(settlement.getStatus()).isEqualTo(
                switch ((int) (settlement.getSettlementDate().toEpochDay() - first.toEpochDay())) {
                    case 0 -> SettlementStatus.PAID;
                    case 1 -> SettlementStatus.CONFIRMED;
                    default -> SettlementStatus.PENDING;
                }));
        // 치킨 하루치: 후라이드+콜라(20,500) + 양념 2(38,000) = 58,500 / 분식: 떡볶이+순대+김밥 2(17,500)
        assertThat(settlements).extracting(Settlement::getTotalAmount).containsOnly(58_500L, 17_500L);

        // 공개 계정으로 로그인은 되지만 비밀번호는 못 바꿈
        mockMvc.perform(post("/api/users/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"democustomer\",\"password\":\"demo-pass-123\"}"))
                .andExpect(status().isOk());
        String bearer = "Bearer " + jwtProvider.createToken("democustomer", Role.CUSTOMER);
        mockMvc.perform(get("/api/users/me").header(HttpHeaders.AUTHORIZATION, bearer))
                .andExpect(jsonPath("$.demoAccount").value(true));
        mockMvc.perform(patch("/api/users/me/password")
                        .header(HttpHeaders.AUTHORIZATION, bearer)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"currentPassword\":\"demo-pass-123\",\"newPassword\":\"hijacked-123\"}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("DEMO_ACCOUNT_PROTECTED"));
    }

    @Test
    void 체험_계정_목록은_관리자_비밀번호를_내려주지_않고_관리자는_비밀번호_없이_체험_로그인한다() throws Exception {
        mockMvc.perform(get("/api/users/demo-accounts"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].role").value("CUSTOMER"))
                .andExpect(jsonPath("$[0].username").value("democustomer"))
                .andExpect(jsonPath("$[0].password").value("demo-pass-123"))
                .andExpect(jsonPath("$[2].role").value("ADMIN"))
                .andExpect(jsonPath("$[2].password").doesNotExist());

        mockMvc.perform(post("/api/users/demo-login/admin"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.accessToken").isNotEmpty())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.cookie().exists("refresh_token"));
    }

    @Test
    void 데모_관리자는_데모_데이터만_보고_다른_매장_정산이나_Outbox는_다룰_수_없다() throws Exception {
        String bearer = "Bearer " + jwtProvider.createToken("demoadmin", Role.ADMIN);
        LocalDate pendingDate = settlementRepository.findAll().stream()
                .map(Settlement::getSettlementDate).max(LocalDate::compareTo).orElseThrow();

        // 데모 매장의 정산은 확정할 수 있다
        mockMvc.perform(get("/api/admin/settlements").param("date", pendingDate.toString())
                        .header(HttpHeaders.AUTHORIZATION, bearer))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2));
        Long pendingId = settlementRepository.findAll().stream()
                .filter(s -> s.getStatus() == SettlementStatus.PENDING).findFirst().orElseThrow().getId();
        mockMvc.perform(patch("/api/admin/settlements/{id}/confirm", pendingId).header(HttpHeaders.AUTHORIZATION, bearer))
                .andExpect(status().isOk());

        // 승인 대기 목록에 데모 신청자만
        mockMvc.perform(get("/api/admin/owner-applications").param("status", "REQUESTED")
                        .header(HttpHeaders.AUTHORIZATION, bearer))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].username").value("demoapplicant"));

        // 시스템 전체 이벤트는 막힘, 매장 미지정 재집계도 막힘
        mockMvc.perform(get("/api/admin/outbox-events").header(HttpHeaders.AUTHORIZATION, bearer))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("DEMO_ADMIN_SCOPE"))
                // 조사를 붙여 만든 "관리을(를)" 같은 문구가 아니라 이유가 담긴 문장 (2026-11-24 배포 확인)
                .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.startsWith("데모 관리자는 Outbox 이벤트를 볼 수 없습니다.")))
                .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString("을(를)"))));
        mockMvc.perform(post("/api/admin/settlements/reaggregate").param("date", pendingDate.toString())
                        .header(HttpHeaders.AUTHORIZATION, bearer))
                .andExpect(status().isForbidden());
    }

    @Test
    void 데모_관리자는_데모_매장_결제만_보고_다른_매장_결제는_환불할_수_없다() throws Exception {
        String bearer = "Bearer " + jwtProvider.createToken("demoadmin", Role.ADMIN);
        Long demoPayments = jdbcTemplate.queryForObject("SELECT count(*) FROM payments", Long.class);
        jdbcTemplate.update("INSERT INTO users (id, password, role, username) VALUES (9001, 'pw', 'OWNER', 'otherowner')");
        jdbcTemplate.update("INSERT INTO stores (id, name, owner_id) VALUES (9001, '다른 매장', 9001)");
        jdbcTemplate.update("INSERT INTO orders (id, delivery_address, status, total_price, user_id, store_id, delivered_at) "
                + "VALUES (9001, '서울시', 'DELIVERY_COMPLETED', 10000, 9001, 9001, now())");
        jdbcTemplate.update("INSERT INTO payments (id, order_id, amount, fee_rate, fee_amount, settlement_amount, payment_method, "
                + "paid_at, status) VALUES (9001, 9001, 10000, 0, 0, 10000, 'CARD', now(), 'COMPLETED')");

        mockMvc.perform(get("/api/admin/payments").param("size", "100").header(HttpHeaders.AUTHORIZATION, bearer))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(demoPayments))
                .andExpect(jsonPath("$[?(@.id == 9001)]").isEmpty());
        mockMvc.perform(patch("/api/admin/payments/9001/refund").header(HttpHeaders.AUTHORIZATION, bearer))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("DEMO_ADMIN_SCOPE"));
    }

    @Test
    void 초기화하면_방문자가_처리한_정산_신청_주문이_처음_상태로_돌아오고_데모_회원은_남는다() throws Exception {
        String bearer = "Bearer " + jwtProvider.createToken("demoadmin", Role.ADMIN);
        Long adminId = userRepository.findByUsername("demoadmin").orElseThrow().getId();
        // 초기화 대상이 아닌 다른 방문자의 매장
        User visitor = userRepository.save(new User("visitor1", "pw", Role.OWNER));
        Store visitorStore = storeRepository.save(new Store("방문자 매장", visitor));
        // 방문자가 처리한 상태: 대기 정산 확정, 대기 신청 승인
        Long pendingId = settlementRepository.findAll().stream()
                .filter(s -> s.getStatus() == SettlementStatus.PENDING).findFirst().orElseThrow().getId();
        mockMvc.perform(patch("/api/admin/settlements/{id}/confirm", pendingId).header(HttpHeaders.AUTHORIZATION, bearer))
                .andExpect(status().isOk());
        Long applicationId = ownerApplicationRepository.findAll().stream()
                .filter(a -> a.getStatus() == OwnerApplicationStatus.REQUESTED).findFirst().orElseThrow().getId();
        mockMvc.perform(patch("/api/admin/owner-applications/{id}/approve", applicationId)
                        .header(HttpHeaders.AUTHORIZATION, bearer))
                .andExpect(status().isOk());

        // 수수료율 변경 이력이 매장을 참조해도 초기화할 수 있어야 한다
        Long demoStoreId = storeRepository.findAll().stream()
                .filter(s -> !s.getId().equals(visitorStore.getId())).findFirst().orElseThrow().getId();
        mockMvc.perform(put("/api/admin/stores/{id}/fee-rate", demoStoreId).header(HttpHeaders.AUTHORIZATION, bearer)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"feeRate\": 0.03}"))
                .andExpect(status().isOk());
        assertThat(jdbcTemplate.queryForObject("SELECT count(*) FROM store_fee_rate_histories", Integer.class)).isOne();

        mockMvc.perform(post("/api/admin/demo-data/reset").header(HttpHeaders.AUTHORIZATION, bearer))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.resetAt").isNotEmpty());

        // 정산과 신청이 처음 상태로 돌아가고 주문과 매장 수는 같다
        assertThat(settlementRepository.findAll()).extracting(Settlement::getStatus).containsExactlyInAnyOrder(
                SettlementStatus.PAID, SettlementStatus.PAID, SettlementStatus.CONFIRMED, SettlementStatus.CONFIRMED,
                SettlementStatus.PENDING, SettlementStatus.PENDING);
        assertThat(ownerApplicationRepository.findAll()).extracting(a -> a.getStatus())
                .containsExactlyInAnyOrder(OwnerApplicationStatus.APPROVED, OwnerApplicationStatus.REQUESTED);
        assertThat(userRepository.findByUsername("demoapplicant").orElseThrow().getRole()).isEqualTo(Role.CUSTOMER);
        assertThat(storeRepository.count()).isEqualTo(3);
        assertThat(storeRepository.findById(visitorStore.getId())).isPresent();
        assertThat(menuRepository.count()).isEqualTo(6);
        assertThat(orderRepository.count()).isEqualTo(13);
        // 로그인 중인 방문자가 끊기지 않도록 회원은 그대로 둔다
        assertThat(userRepository.findByUsername("demoadmin").orElseThrow().getId()).isEqualTo(adminId);

        // 1분 안에 다시 요청하면 429
        mockMvc.perform(post("/api/admin/demo-data/reset").header(HttpHeaders.AUTHORIZATION, bearer))
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.code").value("DEMO_RESET_TOO_FREQUENT"));
    }

    @Test
    void 시드_주문은_주문_결제_배달완료_순서이고_지금보다_늦은_시각이_없다() {
        // 주문 시각이 저장한 시각으로 남으면 결제나 배달보다 늦게 주문한 것으로 보인다
        Integer outOfOrder = jdbcTemplate.queryForObject("""
                SELECT count(*) FROM orders o JOIN payments p ON p.order_id = o.id
                WHERE o.created_at >= p.paid_at OR (o.delivered_at IS NOT NULL AND o.delivered_at <= p.paid_at)
                """, Integer.class);
        assertThat(outOfOrder).isZero();
        Integer future = jdbcTemplate.queryForObject(
                "SELECT count(*) FROM orders WHERE created_at > ? OR delivered_at > ?", Integer.class,
                LocalDateTime.now(clock).plusSeconds(1), LocalDateTime.now(clock).plusSeconds(1));
        assertThat(future).isZero();
        // 결제 전 주문은 주문 시각만 있다
        assertThat(orderRepository.findAll()).filteredOn(o -> o.getStatus() == OrderStatus.ORDER_REQUEST)
                .singleElement().satisfies(o -> assertThat(o.getCreatedAt()).isNotNull());
    }

    @Test
    void 관리자_정산_기본_날짜는_정산이_있는_가장_최근_날짜다() throws Exception {
        String bearer = "Bearer " + jwtProvider.createToken("demoadmin", Role.ADMIN);
        LocalDate latest = settlementRepository.findAll().stream()
                .map(Settlement::getSettlementDate).max(LocalDate::compareTo).orElseThrow();

        mockMvc.perform(get("/api/admin/settlements/latest-date").header(HttpHeaders.AUTHORIZATION, bearer))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.date").value(latest.toString()));

        // 정산이 없으면 null을 주고 화면은 어제 날짜로 연다
        settlementStatusHistoryRepository.deleteAllInBatch();
        settlementRepository.deleteAllInBatch();
        mockMvc.perform(get("/api/admin/settlements/latest-date").header(HttpHeaders.AUTHORIZATION, bearer))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.date").isEmpty());
    }

    @Test
    void 공개_데모_고객은_사장님_전환을_신청할_수_없다() throws Exception {
        String bearer = "Bearer " + jwtProvider.createToken("democustomer", Role.CUSTOMER);

        mockMvc.perform(post("/api/owner-applications")
                        .header(HttpHeaders.AUTHORIZATION, bearer)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"businessName\":\"방문자 가게\"}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("DEMO_ACCOUNT_PROTECTED"));
        assertThat(ownerApplicationRepository.count()).isEqualTo(2); // 시드한 승인·대기 신청 그대로
    }

    @Test
    void 사장님_매장별_주문은_선택한_매장_주문만이고_다른_사장님은_403() throws Exception {
        Store snack = storeRepository.findAll().stream().filter(st -> st.getName().equals("데모 분식")).findFirst().orElseThrow();
        String owner = "Bearer " + jwtProvider.createToken("demoowner", Role.OWNER);

        // 데모 분식: 오늘 2건(수락·주문요청) + 지난 3일 × 1건
        mockMvc.perform(get("/api/stores/{id}/orders", snack.getId()).param("size", "100")
                        .header(HttpHeaders.AUTHORIZATION, owner))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(5))
                .andExpect(jsonPath("$[*].storeName").value(org.hamcrest.Matchers.everyItem(
                        org.hamcrest.Matchers.is("데모 분식"))));

        User other = userRepository.save(new User("owner-other", "pw", Role.OWNER));
        mockMvc.perform(get("/api/stores/{id}/orders", snack.getId())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + jwtProvider.createToken(other.getUsername(), Role.OWNER)))
                .andExpect(status().isForbidden());
    }
}
