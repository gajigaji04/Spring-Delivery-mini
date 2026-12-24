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

import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

// 기존 주문이 있는 DB에 V6을 적용하면 배달완료 주문만 시각이 채워지는지 확인한다
class DeliveredAtMigrationTest {

    private static final LocalDateTime DELIVERED = LocalDateTime.of(2026, 11, 5, 23, 59, 59);
    private static final LocalDateTime CREATED = LocalDateTime.of(2026, 11, 5, 22, 0);

    private static PostgreSQLContainer postgres;
    private static DriverManagerDataSource dataSource;
    private static JdbcTemplate jdbc;

    @BeforeAll
    static void setUp() {
        postgres = new PostgreSQLContainer(DockerImageName.parse("postgres:18"));
        postgres.start();
        dataSource = new DriverManagerDataSource(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword());
        jdbc = new JdbcTemplate(dataSource);

        // V6 이전에는 delivered_at이 없다
        flyway("5").migrate();

        // 주문 1은 updated_at이 배달완료 시각이 된다.
        // 주문 2는 updated_at이 없어 created_at으로 대신한다.
        // 주문 3은 배달 전이라 비어 있어야 한다
        jdbc.update("INSERT INTO users (id, password, role, username) VALUES "
                + "(1, 'pw', 'OWNER', 'owner1'), (2, 'pw', 'CUSTOMER', 'customer1')");
        jdbc.update("INSERT INTO stores (id, name, owner_id) VALUES (1, '치킨집', 1)");
        jdbc.update("INSERT INTO orders (id, delivery_address, status, total_price, user_id, store_id, created_at, updated_at) VALUES "
                        + "(1, '서울시', 'DELIVERY_COMPLETED', 18000, 2, 1, ?, ?), "
                        + "(2, '서울시', 'DELIVERY_COMPLETED', 18000, 2, 1, ?, NULL), "
                        + "(3, '서울시', 'ORDER_ACCEPTED', 18000, 2, 1, ?, ?)",
                CREATED, DELIVERED, CREATED, CREATED, CREATED);

        flyway("latest").migrate();
    }

    @AfterAll
    static void tearDown() {
        postgres.stop();
    }

    private static Flyway flyway(String target) {
        return Flyway.configure()
                .dataSource(dataSource)
                .locations("classpath:db/migration")
                .target(target)
                .load();
    }

    private LocalDateTime deliveredAt(long orderId) {
        return jdbc.queryForObject("SELECT delivered_at FROM orders WHERE id = ?", LocalDateTime.class, orderId);
    }

    @Test
    void 기존_배달완료_주문은_updated_at으로_백필된다() {
        assertThat(deliveredAt(1)).isEqualTo(DELIVERED);
    }

    @Test
    void updated_at이_없으면_created_at으로_백필된다() {
        assertThat(deliveredAt(2)).isEqualTo(CREATED);
    }

    @Test
    void 배달완료_전_주문은_NULL로_남는다() {
        assertThat(deliveredAt(3)).isNull();
    }

    @Test
    void 배달완료_주문에_배달완료_시각이_없으면_DB가_거부한다() {
        assertThatThrownBy(() -> jdbc.update("UPDATE orders SET delivered_at = NULL WHERE id = 1"))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("orders_delivered_at_check");
    }

    @Test
    void 배달완료_전_주문에_배달완료_시각이_있으면_DB가_거부한다() {
        assertThatThrownBy(() -> jdbc.update("UPDATE orders SET delivered_at = ? WHERE id = 3", DELIVERED))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("orders_delivered_at_check");
    }
}
