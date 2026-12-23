package com.sparta.springdeliverymini.service;

import com.jayway.jsonpath.JsonPath;
import com.sparta.springdeliverymini.TestcontainersConfiguration;
import com.sparta.springdeliverymini.entity.Menu;
import com.sparta.springdeliverymini.entity.Role;
import com.sparta.springdeliverymini.entity.Store;
import com.sparta.springdeliverymini.entity.User;
import com.sparta.springdeliverymini.jwt.JwtProvider;
import com.sparta.springdeliverymini.repository.MenuRepository;
import com.sparta.springdeliverymini.repository.OrderRepository;
import com.sparta.springdeliverymini.repository.StoreRepository;
import com.sparta.springdeliverymini.repository.UserRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

// 주문 생성 중복 방지를 실제 HTTP 요청 + PostgreSQL로 검증 (V28)
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class OrderIdempotencyIntegrationTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private JwtProvider jwtProvider;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private OrderService orderService;
    @Autowired private UserRepository userRepository;
    @Autowired private StoreRepository storeRepository;
    @Autowired private MenuRepository menuRepository;
    @Autowired private OrderRepository orderRepository;

    private Menu chicken;
    private Menu cola;

    @BeforeEach
    void setUp() {
        User owner = userRepository.save(new User("owner1", "encoded-password", Role.OWNER));
        userRepository.save(new User("customer1", "encoded-password", Role.CUSTOMER));
        userRepository.save(new User("customer2", "encoded-password", Role.CUSTOMER));
        Store store = storeRepository.save(new Store("치킨집", owner));
        chicken = menuRepository.save(new Menu("후라이드 치킨", 18000, "바삭한 치킨", store));
        cola = menuRepository.save(new Menu("콜라", 2000, "시원한 콜라", store));
    }

    @AfterEach
    void tearDown() {
        orderRepository.deleteAllInBatch();
        menuRepository.deleteAllInBatch();
        storeRepository.deleteAllInBatch();
        userRepository.deleteAllInBatch();
    }

    @Test
    void 같은_키로_다시_보내면_주문을_새로_만들지_않고_같은_주문을_201로_돌려준다() throws Exception {
        MockHttpServletResponse first = send("customer1", "key-1", body(2, "101호"));
        MockHttpServletResponse second = send("customer1", "key-1", body(2, "101호"));

        assertThat(first.getStatus()).isEqualTo(201);
        assertThat(first.getHeader("Idempotent-Replayed")).isNull();
        assertThat(second.getStatus()).isEqualTo(201);
        assertThat(second.getHeader("Idempotent-Replayed")).isEqualTo("true");
        assertThat(id(second)).isEqualTo(id(first));
        assertThat(JsonPath.<Integer>read(json(second), "$.totalPrice")).isEqualTo(38000);
        assertThat(JsonPath.<Integer>read(json(second), "$.items.length()")).isEqualTo(2);
        assertThat(orderRepository.count()).isEqualTo(1);
    }

    @RepeatedTest(3)
    void 같은_키가_동시에_여러_번_와도_주문은_1건이고_모두_같은_주문을_받는다() throws Exception {
        int requests = 8;
        CountDownLatch start = new CountDownLatch(1);
        Set<Integer> ids = new HashSet<>();
        int created = 0;
        try (ExecutorService pool = Executors.newFixedThreadPool(requests)) {
            List<Future<MockHttpServletResponse>> futures = new ArrayList<>();
            for (int i = 0; i < requests; i++) {
                futures.add(pool.submit(() -> {
                    start.await();
                    return send("customer1", "key-1", body(1, null));
                }));
            }
            start.countDown();
            for (Future<MockHttpServletResponse> future : futures) {
                MockHttpServletResponse response = future.get();
                assertThat(response.getStatus()).isEqualTo(201);
                ids.add(id(response));
                created += response.getHeader("Idempotent-Replayed") == null ? 1 : 0;
            }
        }

        assertThat(ids).hasSize(1);
        assertThat(created).isEqualTo(1);
        assertThat(orderRepository.count()).isEqualTo(1);
    }

    @Test
    void 항목_순서와_앞뒤_공백만_다르면_같은_주문으로_본다() throws Exception {
        int first = id(send("customer1", "key-1", body(2, "101호")));
        String reordered = """
                {"items": [{"menuId": %d, "quantity": 1}, {"menuId": %d, "quantity": 2}],
                 "zipCode": "06236", "roadAddress": " 테스트로 1 ", "detailAddress": "101호 ", "deliveryRequest": " "}
                """.formatted(cola.getId(), chicken.getId());
        assertThat(id(send("customer1", "key-1", reordered))).isEqualTo(first);
    }

    @Test
    void 같은_키로_수량이나_주소가_다른_주문을_보내면_422이고_새_주문은_생기지_않는다() throws Exception {
        send("customer1", "key-1", body(2, "101호"));
        for (String other : List.of(body(3, "101호"), body(2, "102호"))) {
            MockHttpServletResponse response = send("customer1", "key-1", other);
            assertThat(response.getStatus()).isEqualTo(422);
            assertThat(JsonPath.<String>read(json(response), "$.code")).isEqualTo("IDEMPOTENCY_KEY_REUSED");
        }
        assertThat(orderRepository.count()).isEqualTo(1);
    }

    @Test
    void 키가_없거나_키가_다르거나_다른_회원이면_각각_새_주문이다() throws Exception {
        for (String key : new String[]{null, null, "key-1", "key-2"}) {
            assertThat(send("customer1", key, body(1, null)).getStatus()).isEqualTo(201);
        }
        assertThat(send("customer2", "key-1", body(1, null)).getHeader("Idempotent-Replayed")).isNull();
        assertThat(orderRepository.count()).isEqualTo(5);
    }

    @Test
    void 재시도는_그_사이_취소된_상태를_그대로_보여_주고_메뉴가_삭제됐어도_받을_수_있다() throws Exception {
        int id = id(send("customer1", "key-1", body(1, null)));
        orderService.cancelOrder((long) id, "customer1");
        jdbc.update("UPDATE menus SET deleted = true");

        MockHttpServletResponse retry = send("customer1", "key-1", body(1, null));

        assertThat(id(retry)).isEqualTo(id);
        assertThat(JsonPath.<String>read(json(retry), "$.status")).isEqualTo("ORDER_CANCELLED");
    }

    @Test
    void 실패한_주문은_키를_차지하지_않아_고친_뒤_같은_키로_주문할_수_있다() throws Exception {
        jdbc.update("UPDATE menus SET deleted = true");
        assertThat(send("customer1", "key-1", body(1, null)).getStatus()).isEqualTo(404);
        jdbc.update("UPDATE menus SET deleted = false");

        assertThat(send("customer1", "key-1", body(2, null)).getStatus()).isEqualTo(201);
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "a b", "키", "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"})
    void 키_형식이_잘못되면_400(String key) throws Exception {
        MockHttpServletResponse response = send("customer1", key, body(1, null));
        assertThat(response.getStatus()).isEqualTo(400);
        assertThat(JsonPath.<String>read(json(response), "$.code")).isEqualTo("INVALID_IDEMPOTENCY_KEY");
        assertThat(orderRepository.count()).isZero();
    }

    @Test
    void 애플리케이션을_거치지_않아도_DB가_같은_회원의_같은_키를_막는다() throws Exception {
        send("customer1", "key-1", body(1, null));
        send("customer1", "key-2", body(1, null));
        assertThatThrownBy(() -> jdbc.update("UPDATE orders SET idempotency_key = 'key-1'"))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> jdbc.update("UPDATE orders SET request_hash = NULL"))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    private MockHttpServletResponse send(String username, String key, String body) throws Exception {
        var request = post("/api/orders")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + jwtProvider.createToken(username, Role.CUSTOMER))
                .contentType(MediaType.APPLICATION_JSON).content(body);
        if (key != null) {
            request.header("Idempotency-Key", key);
        }
        return mockMvc.perform(request).andReturn().getResponse();
    }

    private static String json(MockHttpServletResponse response) {
        return new String(response.getContentAsByteArray(), StandardCharsets.UTF_8);
    }

    private static int id(MockHttpServletResponse response) {
        return JsonPath.read(json(response), "$.id");
    }

    private String body(int quantity, String detailAddress) {
        return """
                {"items": [{"menuId": %d, "quantity": %d}, {"menuId": %d, "quantity": 1}],
                 "zipCode": "06236", "roadAddress": "테스트로 1", "detailAddress": %s}
                """.formatted(chicken.getId(), quantity, cola.getId(),
                detailAddress == null ? "null" : "\"" + detailAddress + "\"");
    }
}
