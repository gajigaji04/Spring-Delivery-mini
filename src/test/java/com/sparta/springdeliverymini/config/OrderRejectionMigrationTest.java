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

// V27(주문 거절 기록)이 V26 데이터가 있는 DB에 적용되고, 어긋난 거절 기록을 DB가 막는지 검증
class OrderRejectionMigrationTest {

    private static PostgreSQLContainer postgres;
    private static JdbcTemplate jdbc;

    @BeforeAll
    static void setUp() {
        postgres = new PostgreSQLContainer(DockerImageName.parse("postgres:18"));
        postgres.start();
        DriverManagerDataSource dataSource =
                new DriverManagerDataSource(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword());
        jdbc = new JdbcTemplate(dataSource);

        migrate(dataSource, "26");
        jdbc.update("INSERT INTO users (id, password, role, username) VALUES (1, 'pw', 'OWNER', 'owner1'), "
                + "(2, 'pw', 'CUSTOMER', 'customer1')");
        jdbc.update("INSERT INTO stores (id, name, owner_id) VALUES (1, '치킨집', 1)");
        jdbc.update("INSERT INTO orders (id, delivery_address, status, total_price, user_id, store_id) VALUES "
                + "(1, '서울시', 'ORDER_CANCELLED', 10000, 2, 1), (2, '서울시', 'PAYMENT_COMPLETED', 20000, 2, 1)");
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
    void 기존_취소_주문은_거절이_아닌_주문으로_남는다() {
        assertThat(jdbc.queryForObject("SELECT count(*) FROM orders WHERE rejected_at IS NULL", Long.class)).isEqualTo(2L);
        assertThat(jdbc.queryForObject("SELECT sum(total_price) FROM orders", Long.class)).isEqualTo(30000L);
    }

    @Test
    void 취소되지_않은_주문이나_일부만_채운_거절_기록은_저장할_수_없다() {
        assertThatThrownBy(() -> jdbc.update("UPDATE orders SET reject_code = 'SOLD_OUT', reject_reason = '재료 소진', "
                + "rejected_at = now() WHERE id = 2")).isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> jdbc.update("UPDATE orders SET reject_code = 'SOLD_OUT', rejected_at = now() WHERE id = 1"))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> jdbc.update("UPDATE orders SET reject_detail = '설명만' WHERE id = 1"))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void 거절과_취소_이벤트를_저장할_수_있고_모르는_종류는_여전히_막는다() {
        assertThat(insertEvent("ORDER_REJECTED")).isEqualTo(1);
        assertThat(insertEvent("ORDER_CANCELLED")).isEqualTo(1); // V31
        assertThatThrownBy(() -> insertEvent("UNKNOWN")).isInstanceOf(DataIntegrityViolationException.class);
    }

    private static int insertEvent(String type) {
        return jdbc.update("INSERT INTO outbox_events (event_id, aggregate_type, aggregate_id, event_type, payload, status, "
                + "attempt_count, next_attempt_at, created_at) VALUES (gen_random_uuid(), 'ORDER', 1, ?, '{}', 'PENDING', 0, "
                + "now(), now())", type);
    }
}
