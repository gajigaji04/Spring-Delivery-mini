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

// V34(정산 대사, 운영자 처리 기록)가 토스 대사 기록·승인 시도가 있는 V33 DB에 적용되는지 검증
class SettlementReconciliationMigrationTest {

    private static PostgreSQLContainer postgres;
    private static JdbcTemplate jdbc;

    @BeforeAll
    static void setUp() {
        postgres = new PostgreSQLContainer(DockerImageName.parse("postgres:18"));
        postgres.start();
        DriverManagerDataSource dataSource =
                new DriverManagerDataSource(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword());
        jdbc = new JdbcTemplate(dataSource);

        migrate(dataSource, "33");
        jdbc.update("INSERT INTO users (id, password, role, username) VALUES (1, 'pw', 'OWNER', 'owner1'), "
                + "(2, 'pw', 'CUSTOMER', 'customer1'), (3, 'pw', 'ADMIN', 'admin')");
        jdbc.update("INSERT INTO stores (id, name, owner_id) VALUES (1, '치킨집', 1)");
        jdbc.update("INSERT INTO orders (id, delivery_address, status, total_price, user_id, store_id) "
                + "VALUES (1, '서울시', 'ORDER_REQUEST', 10000, 2, 1)");
        jdbc.update("INSERT INTO payment_attempts (id, order_id, pg_provider, payment_key, pg_order_id, amount, status, "
                + "next_check_at, requested_at) VALUES (1, 1, 'TOSS', 'pk_1', 'order-1', 10000, 'NEEDS_REVIEW', now(), now())");
        jdbc.update("INSERT INTO reconciliation_runs (id, target_date, status, pg_approved_amount, started_at, finished_at) "
                + "VALUES (1, '2026-12-23', 'COMPLETED', 10000, now(), now())");
        jdbc.update("INSERT INTO reconciliation_mismatches (id, first_run_id, last_run_id, type, status, payment_key, pg_amount) "
                + "VALUES (1, 1, 1, 'PG_ONLY', 'OPEN', 'pk_1', 10000)");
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
    void 기존_대사_기록은_토스_대사로_남고_값이_그대로다() {
        assertThat(jdbc.queryForMap("SELECT kind, compared_approved_amount FROM reconciliation_runs WHERE id = 1"))
                .containsEntry("kind", "TOSS").containsEntry("compared_approved_amount", 10000L);
        assertThat(jdbc.queryForMap("SELECT reference_key, compared_amount FROM reconciliation_mismatches WHERE id = 1"))
                .containsEntry("reference_key", "pk_1").containsEntry("compared_amount", 10000L);
        // 열린 불일치 1건 규칙도 유지
        assertThatThrownBy(() -> jdbc.update("INSERT INTO reconciliation_mismatches (first_run_id, last_run_id, type, status, "
                + "reference_key) VALUES (1, 1, 'PG_ONLY', 'OPEN', 'pk_1')")).isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void 처리자와_처리_내용_없이는_닫을_수_없다() {
        for (String set : new String[]{"status = 'CLOSED', resolved_at = now()",
                "status = 'CLOSED', resolved_at = now(), handled_by = 3", "handled_by = 3, handle_note = '확인'"}) {
            assertThatThrownBy(() -> jdbc.update("UPDATE reconciliation_mismatches SET " + set + " WHERE id = 1"))
                    .isInstanceOf(DataIntegrityViolationException.class);
        }
        assertThatThrownBy(() -> jdbc.update("UPDATE payment_attempts SET status = 'CLOSED', completed_at = now() WHERE id = 1"))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThat(jdbc.update("UPDATE payment_attempts SET status = 'CLOSED', completed_at = now(), handled_by = 3, "
                + "handled_at = now(), handle_note = '토스에서 취소' WHERE id = 1")).isEqualTo(1);
    }
}
