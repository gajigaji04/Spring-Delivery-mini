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

    // 승인 시도 생성 — 같은 결제 키의 동시 요청에도 1행 (예외 없이 0을 돌려주므로 트랜잭션이 깨지지 않음)
    // 네이티브 INSERT라 Auditing이 동작하지 않아 created_at·updated_at도 직접 채움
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

    // 상태를 바꾸기 전 행 잠금 — 결제 기록·보상 취소·복구 작업이 한 번에 하나씩 판단
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT a FROM PaymentAttempt a WHERE a.paymentKey = :paymentKey")
    Optional<PaymentAttempt> findByPaymentKeyForUpdate(@Param("paymentKey") String paymentKey);

    // 확인할 때가 된 행 — 다른 작업자가 잡은 행은 건너뜀 (idx_payment_attempts_open)
    @Query(value = """
            SELECT * FROM payment_attempts
            WHERE status IN ('REQUESTED', 'UNKNOWN') AND next_check_at <= :now
            ORDER BY next_check_at, id
            LIMIT :limit
            FOR UPDATE SKIP LOCKED
            """, nativeQuery = true)
    List<PaymentAttempt> findDueForUpdate(@Param("now") LocalDateTime now, @Param("limit") int limit);

    Optional<PaymentAttempt> findByPaymentKey(String paymentKey);

    // 관리자 목록 (V34) — 처리자 아이디를 함께 조회 (N+1 방지)
    @EntityGraph(attributePaths = "handledBy")
    Slice<PaymentAttempt> findAllByStatus(PaymentAttemptStatus status, Pageable pageable);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT a FROM PaymentAttempt a WHERE a.id = :id")
    Optional<PaymentAttempt> findByIdForUpdate(@Param("id") Long id);

    long countByStatus(PaymentAttemptStatus status);

    // 네이티브인 이유: 부분 인덱스 조건과 같은 식으로 조회 (끝난 행이 쌓여도 비용이 일정)
    @Query(value = "SELECT min(requested_at) FROM payment_attempts WHERE status IN ('REQUESTED', 'UNKNOWN')",
            nativeQuery = true)
    LocalDateTime findOldestOpenRequestedAt();
}
