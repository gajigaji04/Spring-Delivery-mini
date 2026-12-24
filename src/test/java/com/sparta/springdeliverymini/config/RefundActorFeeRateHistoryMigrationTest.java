package com.sparta.springdeliverymini.config;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

// V29(환불 처리자, 수수료율 변경 이력)가 환불·매장 수수료율이 있는 V28 DB에 적용되는지 검증
class RefundActorFeeRateHistoryMigrationTest {

    private static PostgreSQLContainer postgres;
    private static JdbcTemplate jdbc;

    @BeforeAll
    static void setUp() {
        postgres = new PostgreSQLContainer(DockerImageName.parse("postgres:18"));
        postgres.start();
        DriverManagerDataSource dataSource =
                new DriverManagerDataSource(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword());
        jdbc = new JdbcTemplate(dataSource);

        migrate(dataSource, "28");
        jdbc.update("INSERT INTO users (id, password, role, username) VALUES (1, 'pw', 'OWNER', 'owner1'), "
                + "(2, 'pw', 'CUSTOMER', 'customer1'), (3, 'pw', 'ADMIN', 'admin')");
        jdbc.update("INSERT INTO stores (id, name, owner_id, fee_rate) VALUES (1, '치킨집', 1, 0.03)");
        jdbc.update("INSERT INTO orders (id, delivery_address, status, total_price, user_id, store_id, delivered_at) "
                + "VALUES (1, '서울시', 'DELIVERY_COMPLETED', 10000, 2, 1, now())");
        jdbc.update("INSERT INTO payments (id, order_id, amount, fee_rate, fee_amount, settlement_amount, payment_method, "
                + "paid_at, status, refunded_amount) VALUES (1, 1, 10000, 0, 0, 10000, 'CARD', now(), 'PARTIALLY_REFUNDED', 3000)");
        jdbc.update("INSERT INTO payment_refunds (payment_id, amount, fee_amount, settlement_amount, reason, refunded_at) "
                + "VALUES (1, 3000, 0, 3000, '음료 누락', now())");
        migrate(dataSource, "latest");
    }

    @AfterAll
    static void tearDown() {
        postgres.stop();
    }

    private static void migrate(DriverManagerDataSource dataSource, String target) {
        Flyway.configure().dataSource(dataSource).locations("classpath:db/migration").target(target).load().migrate();
    }

    @Test
    void 기존_환불은_금액_그대로_처리자만_비어_있고_수수료율_이력은_지어내지_않는다() {
        assertThat(jdbc.queryForMap("SELECT amount, refunded_by FROM payment_refunds"))
                .containsEntry("amount", 3000L).containsEntry("refunded_by", null);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM store_fee_rate_histories WHERE new_rate = 0.03", Long.class))
                .isZero();
    }

    @Test
    void 처리자가_없거나_값이_그대로거나_범위를_벗어난_이력은_저장할_수_없다() {
        assertThat(insert("NULL", "0", "3")).isEqualTo(1); // 공통 수수료율에서 0%로 바꾸는 것도 변경이다
        for (String[] bad : new String[][]{{"NULL", "0.03", "NULL"}, {"NULL", "NULL", "3"}, {"0.03", "0.03", "3"},
                {"0.03", "1.5", "3"}, {"0.03", "0.05", "99"}}) {
            assertThatThrownBy(() -> insert(bad[0], bad[1], bad[2])).isInstanceOf(DataIntegrityViolationException.class);
        }
    }

    private static int insert(String previous, String next, String actor) {
        return jdbc.update("INSERT INTO store_fee_rate_histories (store_id, previous_rate, new_rate, changed_by, changed_at) "
                + "VALUES (1, " + previous + ", " + next + ", " + actor + ", now())");
    }
}
