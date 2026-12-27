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

// 키가 없던 환불이 여러 건 있는 DB에 유일 조건을 추가해도 그대로 남는지 확인한다
class RefundIdempotencyKeyMigrationTest {

    private static PostgreSQLContainer postgres;
    private static JdbcTemplate jdbc;

    @BeforeAll
    static void setUp() {
        postgres = new PostgreSQLContainer(DockerImageName.parse("postgres:18"));
        postgres.start();
        DriverManagerDataSource dataSource =
                new DriverManagerDataSource(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword());
        jdbc = new JdbcTemplate(dataSource);

        migrate(dataSource, "34");
        jdbc.update("INSERT INTO users (id, password, role, username) VALUES (1, 'pw', 'OWNER', 'owner1'), "
                + "(2, 'pw', 'CUSTOMER', 'customer1')");
        jdbc.update("INSERT INTO stores (id, name, owner_id) VALUES (1, '치킨집', 1)");
        for (int id = 1; id <= 2; id++) {
            jdbc.update("INSERT INTO orders (id, delivery_address, status, total_price, user_id, store_id, delivered_at) "
                    + "VALUES (?, '서울시', 'DELIVERY_COMPLETED', 10000, 2, 1, now())", id);
            jdbc.update("INSERT INTO payments (id, order_id, amount, fee_rate, fee_amount, settlement_amount, payment_method, "
                    + "paid_at, status, refunded_amount) "
                    + "VALUES (?, ?, 10000, 0, 0, 10000, 'CARD', now(), 'PARTIALLY_REFUNDED', 2000)", id, id);
        }
        for (int i = 0; i < 2; i++) {
            jdbc.update("INSERT INTO payment_refunds (payment_id, amount, fee_amount, settlement_amount, reason, refunded_at) "
                    + "VALUES (1, 1000, 0, 1000, '음료 누락', now())");
        }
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
    void 기존_환불은_키가_비어_있고_같은_결제에_같은_키는_한_번만_저장된다() {
        assertThat(jdbc.queryForObject(
                "SELECT count(*) FROM payment_refunds WHERE idempotency_key IS NULL", Long.class)).isEqualTo(2);

        insert(1, "key-1");
        insert(2, "key-1"); // 다른 결제면 같은 키를 쓸 수 있다
        assertThatThrownBy(() -> insert(1, "key-1")).isInstanceOf(DataIntegrityViolationException.class);
    }

    private static void insert(long paymentId, String key) {
        jdbc.update("INSERT INTO payment_refunds (payment_id, amount, fee_amount, settlement_amount, reason, refunded_at, "
                + "idempotency_key) VALUES (?, 500, 0, 500, '환불', now(), ?)", paymentId, key);
    }
}
