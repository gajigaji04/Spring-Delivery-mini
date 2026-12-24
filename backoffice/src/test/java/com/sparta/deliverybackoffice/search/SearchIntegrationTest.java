package com.sparta.deliverybackoffice.search;

import com.fasterxml.jackson.databind.JsonNode;
import com.sparta.deliverybackoffice.support.IntegrationTestSupport;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.web.util.UriComponentsBuilder;

import java.net.URI;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class SearchIntegrationTest extends IntegrationTestSupport {

    @BeforeEach
    void setUp() throws Exception {
        execute("INSERT INTO users (id, username, password, role, created_at, updated_at) VALUES "
                + "(901, 'sr_admin', 'x', 'ADMIN', now(), now()), (902, 'demoadmin', 'x', 'ADMIN', now(), now()), "
                + "(903, 'demoowner', 'x', 'OWNER', now(), now()), (904, 'sr_owner', 'x', 'OWNER', now(), now()), "
                + "(905, 'democustomer', 'x', 'CUSTOMER', now(), now()), "
                + "(906, 'visitor', 'x', 'CUSTOMER', now(), now()), (907, 'srXadmin', 'x', 'CUSTOMER', now(), now())");
        execute("INSERT INTO stores (id, owner_id, name) VALUES (901, 903, '데모 치킨'), (902, 904, '바삭 치킨')");
        order(9001, 905, 901, "2026-03-01 10:00:00");
        order(9002, 906, 901, "2026-03-03 10:00:00");
        order(9003, 906, 902, "2026-03-02 10:00:00");
        execute("INSERT INTO payments (id, order_id, amount, fee_rate, fee_amount, settlement_amount, payment_method, "
                + "paid_at, status, refunded_amount) VALUES (9002, 9002, 10000, 0, 0, 10000, 'CARD', now(), 'COMPLETED', 0)");
    }

    @AfterEach
    void tearDown() throws Exception {
        execute("DELETE FROM payments");
        execute("DELETE FROM orders");
        execute("DELETE FROM stores WHERE id IN (901, 902)");
        execute("DELETE FROM users WHERE id BETWEEN 901 AND 907");
    }

    @Test
    void 회원_아이디_일부와_매장_이름_일부로_대소문자_없이_찾는다() {
        assertThat(search("sr_admin", "VISIT").at("/members/items").findValuesAsText("username")).containsExactly("visitor");
        assertThat(search("sr_admin", "치킨").at("/stores/items").findValuesAsText("name"))
                .containsExactly("데모 치킨", "바삭 치킨");
        // 사장님 아이디로도 매장을 찾는다
        assertThat(search("sr_admin", "sr_owner").at("/stores/items").findValuesAsText("name")).containsExactly("바삭 치킨");
    }

    @Test
    void 밑줄과_퍼센트는_아무_글자가_아니라_그_글자로_찾는다() {
        assertThat(search("sr_admin", "sr_admin").at("/members/items").findValuesAsText("username"))
                .containsExactly("sr_admin");
        assertThat(search("sr_admin", "%%").at("/members/items")).isEmpty();
    }

    @Test
    void 주문은_번호나_회원_아이디나_매장_이름이_정확히_같을_때_최신순으로_찾는다() {
        assertThat(orderIds("sr_admin", "9001")).containsExactly("9001");
        assertThat(orderIds("sr_admin", "#9001")).containsExactly("9001");
        assertThat(orderIds("sr_admin", "visitor")).containsExactly("9002", "9003");
        assertThat(orderIds("sr_admin", "데모 치킨")).containsExactly("9002", "9001");
        assertThat(orderIds("sr_admin", "visit")).isEmpty();

        JsonNode orders = search("sr_admin", "visitor").at("/orders/items");
        assertThat(orders.get(0).get("customerUsername").asText()).isEqualTo("visitor");
        assertThat(orders.get(0).get("storeName").asText()).isEqualTo("데모 치킨");
        assertThat(orders.get(0).get("totalPrice").asLong()).isEqualTo(10_000);
        assertThat(orders.get(0).get("paymentStatus").asText()).isEqualTo("COMPLETED");
        assertThat(orders.get(1).get("paymentStatus").isNull()).isTrue();
    }

    @Test
    void 열_건이_넘으면_열_건만_주고_더_있다고_알린다() throws Exception {
        for (int i = 0; i < 9; i++) {
            order(9010 + i, 906, 902, "2026-03-0" + (i + 1) + " 12:00:00");
        }
        JsonNode orders = search("sr_admin", "visitor").get("orders");

        assertThat(orders.get("items")).hasSize(10);
        assertThat(orders.get("hasMore").asBoolean()).isTrue();
        assertThat(orders.at("/items/0/id").asLong()).isEqualTo(9018);
        assertThat(search("sr_admin", "바삭 치킨").at("/orders/hasMore").asBoolean()).isFalse();
    }

    @Test
    void 체험_관리자는_데모_회원과_데모_매장만_찾고_다른_회원_아이디는_보지_못한다() {
        assertThat(search("demoadmin", "demo").at("/members/items").findValuesAsText("username"))
                .containsExactly("demoadmin", "democustomer", "demoowner");
        assertThat(search("demoadmin", "visitor").at("/members/items")).isEmpty();
        assertThat(search("demoadmin", "치킨").at("/stores/items").findValuesAsText("name")).containsExactly("데모 치킨");
        assertThat(search("demoadmin", "sr_owner").at("/stores/items")).isEmpty();

        // 다른 회원의 아이디로는 데모 매장 주문도 찾을 수 없음 (있는 아이디인지 떠볼 수 없도록)
        assertThat(orderIds("demoadmin", "visitor")).isEmpty();
        assertThat(orderIds("demoadmin", "9003")).isEmpty();
        assertThat(orderIds("demoadmin", "바삭 치킨")).isEmpty();
        assertThat(orderIds("demoadmin", "democustomer")).containsExactly("9001");

        JsonNode orders = search("demoadmin", "데모 치킨").at("/orders/items");
        assertThat(orders.findValuesAsText("id")).containsExactly("9002", "9001");
        assertThat(orders.get(0).get("customerUsername").isNull()).isTrue();
        assertThat(orders.get(1).get("customerUsername").asText()).isEqualTo("democustomer");
    }

    @Test
    void 검색어가_너무_짧거나_길면_400() {
        for (String q : new String[]{"", " ", "a", "a".repeat(51), "a\0b"}) {
            assertThat(call("sr_admin", HttpMethod.GET, uri(q), null, 400).get("message").asText()).contains("2자 이상");
        }
        call("sr_admin", HttpMethod.GET, uri("9"), null, 200);
        call("sr_admin", HttpMethod.GET, uri("9".repeat(30)), null, 200);
        call("sr_admin", HttpMethod.GET, "/api/backoffice/search", null, 400);
    }

    @Test
    void 관리자가_아니면_403() {
        call("sr_owner", HttpMethod.GET, uri("demo"), null, 403);
    }

    private JsonNode search(String username, String q) {
        return call(username, HttpMethod.GET, uri(q), null, 200);
    }

    private List<String> orderIds(String username, String q) {
        return search(username, q).at("/orders/items").findValuesAsText("id");
    }

    private URI uri(String q) {
        return UriComponentsBuilder.fromUriString(baseUrl() + "/api/backoffice/search")
                .queryParam("q", "{q}").encode().buildAndExpand(q).toUri();
    }

    private void order(long id, long userId, long storeId, String at) throws Exception {
        execute("INSERT INTO orders (id, user_id, store_id, total_price, delivery_address, status, created_at) "
                + "VALUES (%d, %d, %d, 10000, '주소', 'ORDER_REQUEST', '%s')".formatted(id, userId, storeId, at));
    }
}
