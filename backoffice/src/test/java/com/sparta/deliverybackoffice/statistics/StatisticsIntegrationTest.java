package com.sparta.deliverybackoffice.statistics;

import com.fasterxml.jackson.databind.JsonNode;
import com.sparta.deliverybackoffice.support.IntegrationTestSupport;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;

import static org.assertj.core.api.Assertions.assertThat;

// 조회 기간은 2026-03-10 ~ 2026-03-12. 매장 901 = 데모 사장님, 902 = 다른 사장님
class StatisticsIntegrationTest extends IntegrationTestSupport {

    private static final String SALES = "/api/backoffice/statistics/sales";
    private static final String PERIOD = SALES + "?from=2026-03-10&to=2026-03-12";

    @BeforeEach
    void setUp() throws Exception {
        execute("INSERT INTO users (id, username, password, role, created_at, updated_at) VALUES "
                + "(901, 'stat_admin', 'x', 'ADMIN', now(), now()), (902, 'demoadmin', 'x', 'ADMIN', now(), now()), "
                + "(903, 'demoowner', 'x', 'OWNER', now(), now()), (904, 'stat_owner', 'x', 'OWNER', now(), now())");
        execute("INSERT INTO stores (id, owner_id, name) VALUES (901, 903, '데모 매장'), (902, 904, '다른 매장')");

        // 기간 경계: 첫날 00:00과 마지막 날 끝은 포함, 다음 날 00:00과 전날 끝은 제외
        payment(1, 901, 10_000, "2026-03-10 00:00:00", "COMPLETED");
        payment(2, 902, 30_000, "2026-03-12 23:59:59.999999", "COMPLETED");
        payment(3, 902, 70_000, "2026-03-13 00:00:00", "COMPLETED");
        // 기간 전에 결제하고 기간 안에 두 번 나눠 환불
        payment(4, 902, 50_000, "2026-03-09 23:59:59", "PARTIALLY_REFUNDED");
        refund(4, 5_000, "2026-03-10 09:00:00");
        refund(4, 3_000, "2026-03-12 09:00:00");
        // 같은 날 결제와 부분 환불 2번 — 조인으로 매출이 두 번 더해지면 안 됨
        payment(5, 901, 20_000, "2026-03-12 10:00:00", "PARTIALLY_REFUNDED");
        refund(5, 1_000, "2026-03-12 11:00:00");
        refund(5, 1_000, "2026-03-12 12:00:00");
        // 배달 전 취소는 매출이 아님
        payment(6, 901, 90_000, "2026-03-11 10:00:00", "CANCELLED");
        // 결제하지 않은 주문
        order(7, 901, 15_000, "2026-03-11 11:00:00", "ORDER_REQUEST");
    }

    @AfterEach
    void tearDown() throws Exception {
        execute("DELETE FROM payment_refunds");
        execute("DELETE FROM payments");
        execute("DELETE FROM orders");
        execute("DELETE FROM stores WHERE id IN (901, 902)");
        execute("DELETE FROM users WHERE id BETWEEN 901 AND 904");
    }

    @Test
    void 결제일_기준_매출과_환불일_기준_환불을_날짜별로_집계하고_빈_날은_0이다() {
        JsonNode body = call("stat_admin", HttpMethod.GET, PERIOD, null, 200);

        JsonNode daily = body.get("daily");
        assertThat(daily.findValuesAsText("date")).containsExactly("2026-03-10", "2026-03-11", "2026-03-12");
        assertDay(daily.get(0), 1, 10_000, 5_000, 500 - 250);
        assertDay(daily.get(1), 0, 0, 0, 0);
        assertDay(daily.get(2), 2, 50_000, 5_000, 2_500 - 250);

        JsonNode summary = body.get("summary");
        assertThat(summary.get("paymentCount").asLong()).isEqualTo(3);
        assertThat(summary.get("salesAmount").asLong()).isEqualTo(60_000);
        assertThat(summary.get("refundAmount").asLong()).isEqualTo(10_000);
        assertThat(summary.get("netSalesAmount").asLong()).isEqualTo(50_000);
        assertThat(summary.get("feeAmount").asLong()).isEqualTo(2_500);
    }

    @Test
    void 주문_상태별_건수는_주문일_기준이고_결제하지_않은_주문도_센다() {
        JsonNode statuses = call("stat_admin", HttpMethod.GET, PERIOD, null, 200).get("orderStatuses");

        assertThat(statuses.findValuesAsText("status"))
                .containsExactly("DELIVERY_COMPLETED", "ORDER_CANCELLED", "ORDER_REQUEST");
        assertThat(statuses.findValuesAsText("count")).containsExactly("3", "1", "1");
    }

    @Test
    void 매장별_매출은_큰_순서이고_합이_전체_매출과_같다() {
        JsonNode body = call("stat_admin", HttpMethod.GET, PERIOD, null, 200);

        // 두 매장의 매출이 30,000원으로 같음 → 매장 번호 순
        assertThat(body.get("topStores").findValuesAsText("storeName")).containsExactly("데모 매장", "다른 매장");
        assertThat(body.get("topStores").findValuesAsText("salesAmount")).containsExactly("30000", "30000");

        JsonNode lastDay = call("stat_admin", HttpMethod.GET, SALES + "?from=2026-03-12&to=2026-03-12", null, 200);
        assertThat(lastDay.get("topStores").findValuesAsText("storeName")).containsExactly("다른 매장", "데모 매장");
    }

    @Test
    void 체험_관리자는_데모_매장의_통계만_본다() {
        JsonNode body = call("demoadmin", HttpMethod.GET, PERIOD, null, 200);

        assertThat(body.get("topStores").findValuesAsText("storeName")).containsExactly("데모 매장");
        assertThat(body.get("summary").get("salesAmount").asLong()).isEqualTo(30_000);
        assertThat(body.get("summary").get("refundAmount").asLong()).isEqualTo(2_000);
        assertThat(body.get("summary").get("feeAmount").asLong()).isEqualTo(1_400);
        assertThat(body.get("orderStatuses").findValuesAsText("count")).containsExactly("2", "1", "1");
    }

    @Test
    void 데모_사장님이_없으면_체험_관리자에게_전체가_아니라_빈_통계를_준다() throws Exception {
        execute("UPDATE users SET username = 'renamed' WHERE id = 903");

        JsonNode body = call("demoadmin", HttpMethod.GET, PERIOD, null, 200);

        assertThat(body.get("summary").get("salesAmount").asLong()).isZero();
        assertThat(body.get("orderStatuses")).isEmpty();
        assertThat(body.get("topStores")).isEmpty();
        assertThat(body.get("daily")).hasSize(3);
    }

    @Test
    void 기간은_90일까지이고_잘못된_기간은_400() {
        assertThat(call("stat_admin", HttpMethod.GET, SALES + "?from=2026-01-01&to=2026-03-31", null, 200)
                .get("daily")).hasSize(90);
        assertThat(call("stat_admin", HttpMethod.GET, SALES + "?from=2026-01-01&to=2026-04-01", null, 400)
                .get("message").asText()).contains("최대 90일");
        call("stat_admin", HttpMethod.GET, SALES + "?from=2026-03-12&to=2026-03-11", null, 400);
        call("stat_admin", HttpMethod.GET, SALES + "?from=0001-01-01&to=0001-01-02", null, 400);
        call("stat_admin", HttpMethod.GET, SALES + "?from=2026-02-30&to=2026-03-11", null, 400);
        call("stat_admin", HttpMethod.GET, SALES + "?from=2026-03-11", null, 400);
    }

    @Test
    void 관리자가_아니면_403() {
        call("stat_owner", HttpMethod.GET, PERIOD, null, 403);
    }

    private void assertDay(JsonNode day, long count, long sales, long refund, long fee) {
        assertThat(day.get("paymentCount").asLong()).isEqualTo(count);
        assertThat(day.get("salesAmount").asLong()).isEqualTo(sales);
        assertThat(day.get("refundAmount").asLong()).isEqualTo(refund);
        assertThat(day.get("feeAmount").asLong()).isEqualTo(fee);
    }

    private void order(long id, long storeId, long price, String at, String status) throws Exception {
        String deliveredAt = status.equals("DELIVERY_COMPLETED") ? "'" + at + "'" : "NULL";
        execute("INSERT INTO orders (id, user_id, store_id, total_price, delivery_address, status, created_at, delivered_at) "
                + "VALUES (%d, 904, %d, %d, '주소', '%s', '%s', %s)".formatted(id, storeId, price, status, at, deliveredAt));
    }

    // 수수료 5%
    private void payment(long id, long storeId, long amount, String paidAt, String status) throws Exception {
        boolean cancelled = status.equals("CANCELLED");
        order(id, storeId, amount, paidAt, cancelled ? "ORDER_CANCELLED" : "DELIVERY_COMPLETED");
        execute(("INSERT INTO payments (id, order_id, amount, fee_rate, fee_amount, settlement_amount, payment_method, "
                + "paid_at, status, cancelled_at, refunded_amount) "
                + "VALUES (%d, %d, %d, 0.05, %d, %d, 'CARD', '%s', '%s', %s, %d)").formatted(
                id, id, amount, amount / 20, amount - amount / 20, paidAt, status,
                cancelled ? "'" + paidAt + "'" : "NULL", status.equals("PARTIALLY_REFUNDED") ? 1 : 0));
    }

    private void refund(long paymentId, long amount, String at) throws Exception {
        execute(("INSERT INTO payment_refunds (payment_id, amount, fee_amount, settlement_amount, reason, refunded_at) "
                + "VALUES (%d, %d, %d, %d, '테스트', '%s')").formatted(
                paymentId, amount, amount / 20, amount - amount / 20, at));
    }
}
