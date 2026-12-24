package com.sparta.springdeliverymini.repository;

import com.sparta.springdeliverymini.entity.PaymentAttempt;
import com.sparta.springdeliverymini.entity.PaymentAttemptStatus;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Slice;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

public interface PaymentAttemptRepository extends JpaRepository<PaymentAttempt, Long> {

    // 같은 결제 키가 동시에 와도 한 행만 만든다. 이미 있으면 예외 없이 0을 돌려줘 트랜잭션이 이어진다.
    // 네이티브 INSERT라 Auditing이 동작하지 않아 시각도 직접 넣는다
    @Modifying
    @Query(value = """
            INSERT INTO payment_attempts (order_id, pg_provider, payment_key, pg_order_id, amount, status,
                                          next_check_at, requested_at, created_at, updated_at)
            VALUES (:orderId, 'TOSS', :paymentKey, :pgOrderId, :amount, 'REQUESTED', :nextCheckAt, :now, :now, :now)
            ON CONFLICT (payment_key) DO NOTHING
            """, nativeQuery = true)
    int insertIfAbsent(@Param("orderId") Long orderId, @Param("paymentKey") String paymentKey,
                       @Param("pgOrderId") String pgOrderId, @Param("amount") long amount,
                       @Param("nextCheckAt") LocalDateTime nextCheckAt, @Param("now") LocalDateTime now);

    // 결제 기록, 보상 취소, 복구 작업이 한 번에 하나씩 판단하도록 행을 잠근다
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT a FROM PaymentAttempt a WHERE a.paymentKey = :paymentKey")
    Optional<PaymentAttempt> findByPaymentKeyForUpdate(@Param("paymentKey") String paymentKey);

    // 다른 작업자가 잡은 행은 건너뛴다
    @Query(value = """
            SELECT * FROM payment_attempts
            WHERE status IN ('REQUESTED', 'UNKNOWN') AND next_check_at <= :now
            ORDER BY next_check_at, id
            LIMIT :limit
            FOR UPDATE SKIP LOCKED
            """, nativeQuery = true)
    List<PaymentAttempt> findDueForUpdate(@Param("now") LocalDateTime now, @Param("limit") int limit);

    Optional<PaymentAttempt> findByPaymentKey(String paymentKey);

    // 응답에 처리자 아이디가 들어가므로 함께 조회한다
    @EntityGraph(attributePaths = "handledBy")
    Slice<PaymentAttempt> findAllByStatus(PaymentAttemptStatus status, Pageable pageable);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT a FROM PaymentAttempt a WHERE a.id = :id")
    Optional<PaymentAttempt> findByIdForUpdate(@Param("id") Long id);

    long countByStatus(PaymentAttemptStatus status);

    // 부분 인덱스를 쓰도록 조건을 인덱스와 같게 적는다
    @Query(value = "SELECT min(requested_at) FROM payment_attempts WHERE status IN ('REQUESTED', 'UNKNOWN')",
            nativeQuery = true)
    LocalDateTime findOldestOpenRequestedAt();
}
