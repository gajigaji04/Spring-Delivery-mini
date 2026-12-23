package com.sparta.deliverybackoffice.history;

import com.fasterxml.jackson.databind.JsonNode;
import com.sparta.deliverybackoffice.support.IntegrationTestSupport;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class HistoryIntegrationTest extends IntegrationTestSupport {

    private static final String HISTORIES = "/api/backoffice/histories";

    @BeforeEach
    void setUp() throws Exception {
        execute("INSERT INTO users (id, username, password, role, created_at, updated_at) VALUES "
                + "(901, 'hs_admin', 'x', 'ADMIN', now(), now()), (902, 'demoadmin', 'x', 'ADMIN', now(), now()), "
                + "(903, 'demoowner', 'x', 'OWNER', now(), now()), (904, 'hs_owner', 'x', 'OWNER', now(), now()), "
                + "(905, 'demoapplicant', 'x', 'CUSTOMER', now(), now()), (906, 'visitor', 'x', 'CUSTOMER', now(), now())");
        execute("INSERT INTO stores (id, owner_id, name) VALUES (901, 903, '데모 치킨'), (902, 904, '바삭 치킨')");
        settlement(901, 901, "2026-03-01");
        settlement(902, 902, "2026-03-01");
        // 스케줄러 집계(처리자 없음)는 이력에 나오지 않음
        execute("INSERT INTO settlement_status_histories (settlement_id, from_status, to_status, actor_user_id, changed_at) VALUES "
                + "(901, NULL, 'PENDING', NULL, '2026-03-02 01:10:00'), "
                + "(901, 'PENDING', 'CONFIRMED', 902, '2026-03-02 09:00:00'), "
                + "(901, 'CONFIRMED', 'PAID', 901, '2026-03-02 10:00:00'), "
                + "(902, 'PENDING', 'CONFIRMED', 901, '2026-03-02 11:00:00')");
        execute("INSERT INTO owner_applications (user_id, business_name, status, reject_reason, requested_at, decided_at, decided_by) VALUES "
                + "(905, '데모 상호', 'REJECTED', '상호 확인 불가', '2026-03-01', '2026-03-02 12:00:00', 902), "
                + "(906, '방문 상호', 'APPROVED', NULL, '2026-03-01', '2026-03-02 13:00:00', 901), "
                + "(906, '대기 상호', 'REQUESTED', NULL, '2026-03-01', NULL, NULL)");
        execute("INSERT INTO orders (id, user_id, store_id, total_price, delivery_address, status, created_at, delivered_at) "
                + "VALUES (9001, 906, 901, 10000, '주소', 'DELIVERY_COMPLETED', '2026-03-01', '2026-03-01')");
        execute("INSERT INTO payments (id, order_id, amount, fee_rate, fee_amount, settlement_amount, payment_method, paid_at, "
                + "status, refunded_amount) VALUES (9101, 9001, 10000, 0, 0, 10000, 'CARD', '2026-03-01', 'PARTIALLY_REFUNDED', 3000)");
        execute("INSERT INTO payment_refunds (payment_id, amount, fee_amount, settlement_amount, reason, refunded_at) "
                + "VALUES (9101, 3000, 0, 3000, '음식 누락', '2026-03-02 14:00:00')");
        execute("INSERT INTO store_fee_rate_histories (store_id, previous_rate, new_rate, changed_by, changed_at) VALUES "
                + "(901, NULL, 0.035, 902, '2026-02-01 09:00:00'), (901, 0.035, 0, 901, '2026-02-01 10:00:00'), "
                + "(902, 0.1, NULL, 901, '2026-02-01 11:00:00')");
    }

    @AfterEach
    void tearDown() throws Exception {
        execute("DELETE FROM store_fee_rate_histories");
        execute("DELETE FROM payment_refunds");
        execute("DELETE FROM payments");
        execute("DELETE FROM orders");
        execute("DELETE FROM owner_applications");
        execute("DELETE FROM settlement_status_histories");
        execute("DELETE FROM settlements");
        execute("DELETE FROM stores WHERE id IN (901, 902)");
        execute("DELETE FROM users WHERE id BETWEEN 901 AND 906");
    }

    @Test
    void 여러_종류의_처리를_최신순으로_합쳐_보여_주고_스케줄러_집계와_대기_신청은_뺀다() {
        JsonNode items = call("hs_admin", HttpMethod.GET, HISTORIES, null, 200).get("items");

        assertThat(items.findValuesAsText("action"))
                .containsExactly("REFUNDED", "APPROVED", "REJECTED", "CONFIRMED", "PAID", "CONFIRMED",
                        "FEE_RATE_CHANGED", "FEE_RATE_CHANGED", "FEE_RATE_CHANGED");
        assertThat(items.findValuesAsText("actor"))
                .containsExactly("null", "hs_admin", "demoadmin", "hs_admin", "hs_admin", "demoadmin",
                        "hs_admin", "hs_admin", "demoadmin");

        JsonNode refund = items.get(0);
        assertThat(refund.get("type").asText()).isEqualTo("REFUND");
        assertThat(refund.get("targetId").asLong()).isEqualTo(9001); // 결제 번호가 아니라 주문 번호
        assertThat(refund.get("subject").asText()).isEqualTo("데모 치킨");
        assertThat(refund.get("detail").asText()).isEqualTo("음식 누락");
        assertThat(refund.get("amount").asLong()).isEqualTo(3000);
        assertThat(items.get(1).get("subject").asText()).isEqualTo("방문 상호 (visitor)");
        assertThat(items.get(2).get("detail").asText()).isEqualTo("상호 확인 불가");
        assertThat(items.get(4).get("detail").asText()).isEqualTo("2026-03-01");
        assertThat(items.get(4).get("processedAt").asText()).startsWith("2026-03-02T10:00");
    }

    @Test
    void 종류로_거를_수_있다() {
        assertThat(actions("hs_admin", "SETTLEMENT")).containsExactly("CONFIRMED", "PAID", "CONFIRMED");
        assertThat(actions("hs_admin", "OWNER_APPLICATION")).containsExactly("APPROVED", "REJECTED");
        assertThat(actions("hs_admin", "REFUND")).containsExactly("REFUNDED");
    }

    @Test
    void 체험_관리자는_데모_매장과_데모_회원의_이력만_보고_실제_관리자_아이디는_보지_못한다() {
        JsonNode items = call("demoadmin", HttpMethod.GET, HISTORIES, null, 200).get("items");

        assertThat(items.findValuesAsText("action")).containsExactly("REFUNDED", "REJECTED", "PAID", "CONFIRMED",
                "FEE_RATE_CHANGED", "FEE_RATE_CHANGED");
        assertThat(items.findValuesAsText("actor")).containsExactly("null", "demoadmin", "null", "demoadmin",
                "null", "demoadmin");
        assertThat(items.toString()).doesNotContain("hs_admin", "visitor", "바삭");
    }

    @Test
    void 환불한_관리자를_보여_주되_체험_관리자에게는_실제_관리자를_가린다() throws Exception {
        execute("INSERT INTO payment_refunds (payment_id, amount, fee_amount, settlement_amount, reason, refunded_at, refunded_by) "
                + "VALUES (9101, 1, 0, 1, '실제', '2026-03-03', 901), (9101, 1, 0, 1, '체험', '2026-03-04', 902)");

        assertThat(actors("hs_admin", "REFUND")).containsExactly("demoadmin", "hs_admin", "null"); // 마지막은 V29 이전 환불
        assertThat(actors("demoadmin", "REFUND")).containsExactly("demoadmin", "null", "null");
    }

    @Test
    void 수수료율_변경은_이전_값과_새_값을_퍼센트로_보여_주고_해제와_0퍼센트를_구분한다() {
        JsonNode items = call("hs_admin", HttpMethod.GET, HISTORIES + "?type=FEE_RATE", null, 200).get("items");

        assertThat(items.findValuesAsText("detail"))
                .containsExactly("10% → 공통 수수료율", "3.5% → 0%", "공통 수수료율 → 3.5%");
        assertThat(items.get(1).get("targetId").asLong()).isEqualTo(901);
        assertThat(items.get(1).get("subject").asText()).isEqualTo("데모 치킨");
    }

    @Test
    void 스무_건씩_나눠_주고_다음_페이지가_있는지_알린다() throws Exception {
        execute("INSERT INTO payment_refunds (payment_id, amount, fee_amount, settlement_amount, reason, refunded_at) "
                + "SELECT 9101, 1, 0, 1, '환불' || g, '2026-02-01' FROM generate_series(1, 20) g");

        JsonNode first = call("hs_admin", HttpMethod.GET, HISTORIES + "?type=REFUND", null, 200);
        JsonNode second = call("hs_admin", HttpMethod.GET, HISTORIES + "?type=REFUND&page=1", null, 200);

        assertThat(first.get("items")).hasSize(20);
        assertThat(first.get("hasNext").asBoolean()).isTrue();
        // 처리 시각이 같아도 순서가 고정돼 페이지 사이에 빠지거나 겹치지 않음
        assertThat(second.get("items").findValuesAsText("detail")).containsExactly("환불1");
        assertThat(second.get("hasNext").asBoolean()).isFalse();
    }

    @Test
    void 잘못된_종류와_페이지는_400_관리자가_아니면_403() {
        call("hs_admin", HttpMethod.GET, HISTORIES + "?type=NONE", null, 400);
        call("hs_admin", HttpMethod.GET, HISTORIES + "?page=-1", null, 400);
        call("hs_admin", HttpMethod.GET, HISTORIES + "?page=1001", null, 400);
        call("hs_owner", HttpMethod.GET, HISTORIES, null, 403);
    }

    private List<String> actors(String username, String type) {
        return call(username, HttpMethod.GET, HISTORIES + "?type=" + type, null, 200).get("items").findValuesAsText("actor");
    }

    private List<String> actions(String username, String type) {
        return call(username, HttpMethod.GET, HISTORIES + "?type=" + type, null, 200).get("items").findValuesAsText("action");
    }

    private void settlement(long id, long storeId, String date) throws Exception {
        execute(("INSERT INTO settlements (id, store_id, settlement_date, payment_count, total_amount, total_fee, "
                + "sales_settlement_amount, refund_count, refund_amount, refund_fee, refund_settlement_amount, "
                + "carried_in_amount, carried_out_amount, settlement_amount, status) "
                + "VALUES (%d, %d, '%s', 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 'PENDING')").formatted(id, storeId, date));
    }
}
