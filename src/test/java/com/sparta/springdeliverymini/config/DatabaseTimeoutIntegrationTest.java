package com.sparta.springdeliverymini.config;

import com.sparta.springdeliverymini.TestcontainersConfiguration;
import com.sparta.springdeliverymini.entity.Role;
import com.sparta.springdeliverymini.entity.Store;
import com.sparta.springdeliverymini.entity.User;
import com.sparta.springdeliverymini.repository.StoreRepository;
import com.sparta.springdeliverymini.repository.UserRepository;
import com.zaxxer.hikari.HikariDataSource;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;

import javax.sql.DataSource;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

// 타임아웃 설정이 실제 커넥션에 적용되고 무한 대기 대신 예외가 나는지 확인한다.
// 기다리는 시간을 줄이려고 그 트랜잭션 안에서만 SET LOCAL로 짧게 바꾼다
@SpringBootTest
@Import(TestcontainersConfiguration.class)
class DatabaseTimeoutIntegrationTest {

    @Autowired
    private DataSource dataSource;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private TransactionTemplate transactionTemplate;

    @Autowired
    private EntityManager entityManager;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private StoreRepository storeRepository;

    private final ExecutorService executor = Executors.newSingleThreadExecutor();

    @AfterEach
    void tearDown() {
        executor.shutdownNow();
        // 참조하는 쪽부터 지운다
        storeRepository.deleteAllInBatch();
        userRepository.deleteAllInBatch();
    }

    @Test
    void 풀의_커넥션에_잠금_대기와_문장_실행_타임아웃이_적용된다() {
        assertThat(jdbcTemplate.queryForObject("SHOW lock_timeout", String.class)).isEqualTo("5s");
        assertThat(jdbcTemplate.queryForObject("SHOW statement_timeout", String.class)).isEqualTo("30s");
    }

    @Test
    void 커넥션_풀_크기와_대기_시간이_설정값과_같다() {
        HikariDataSource hikari = (HikariDataSource) dataSource;
        assertThat(hikari.getMaximumPoolSize()).isEqualTo(10);
        assertThat(hikari.getConnectionTimeout()).isEqualTo(10_000);
    }

    @Test
    void 다른_트랜잭션이_잡은_행_잠금을_lock_timeout보다_오래_기다리면_실패한다() throws Exception {
        Long storeId = saveStore();

        try (HeldLock ignored = holdStoreLock(storeId)) {
            assertThatThrownBy(() -> transactionTemplate.executeWithoutResult(status -> {
                entityManager.createNativeQuery("SET LOCAL lock_timeout = '300ms'").executeUpdate();
                storeRepository.findByIdForUpdate(storeId);
            })).isInstanceOf(PessimisticLockingFailureException.class);
        }

        // 실패한 트랜잭션이 커넥션이나 잠금을 남기지 않았다
        transactionTemplate.executeWithoutResult(status ->
                assertThat(storeRepository.findByIdForUpdate(storeId)).isPresent());
    }

    @Test
    void 문장_실행이_statement_timeout을_넘으면_실패한다() throws Exception {
        Long storeId = saveStore();

        // lock_timeout을 끄고 statement_timeout만으로 끊기는지 본다
        try (HeldLock ignored = holdStoreLock(storeId)) {
            assertThatThrownBy(() -> transactionTemplate.executeWithoutResult(status -> {
                entityManager.createNativeQuery("SET LOCAL lock_timeout = 0").executeUpdate();
                entityManager.createNativeQuery("SET LOCAL statement_timeout = '300ms'").executeUpdate();
                storeRepository.findByIdForUpdate(storeId);
            })).isInstanceOf(QueryTimeoutException.class);
        }
    }

    private Long saveStore() {
        User owner = userRepository.save(new User("timeout-owner", "encoded-password", Role.OWNER));
        return storeRepository.save(new Store("타임아웃 테스트 매장", owner)).getId();
    }

    // 다른 스레드의 트랜잭션에서 매장 행 잠금을 잡고, close() 때까지 유지
    private HeldLock holdStoreLock(Long storeId) throws Exception {
        CountDownLatch locked = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        Future<?> holder = executor.submit(() -> transactionTemplate.executeWithoutResult(status -> {
            storeRepository.findByIdForUpdate(storeId);
            locked.countDown();
            try {
                release.await(30, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }));
        assertThat(locked.await(10, TimeUnit.SECONDS)).as("잠금을 잡는 트랜잭션이 시작됨").isTrue();
        return () -> {
            release.countDown();
            holder.get(10, TimeUnit.SECONDS); // 잠금을 잡은 트랜잭션이 끝나기를 기다린다
        };
    }

    private interface HeldLock extends AutoCloseable {
    }
}
