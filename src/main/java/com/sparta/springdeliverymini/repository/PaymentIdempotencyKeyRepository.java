package com.sparta.springdeliverymini.repository;

import com.sparta.springdeliverymini.entity.PaymentIdempotencyKey;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.Optional;

public interface PaymentIdempotencyKeyRepository extends JpaRepository<PaymentIdempotencyKey, Long> {

    // 처음 응답을 다시 만들 때 필요한 결제를 함께 조회한다
    @Query("""
            SELECT k FROM PaymentIdempotencyKey k
            JOIN FETCH k.payment
            WHERE k.user.id = :userId AND k.idempotencyKey = :idempotencyKey
            """)
    Optional<PaymentIdempotencyKey> findByUserIdAndKey(@Param("userId") Long userId,
                                                       @Param("idempotencyKey") String idempotencyKey);

    // 지운 뒤 같은 키로 다시 와도 이미 결제된 주문이라 409로 끝난다
    @Transactional
    @Modifying
    @Query(value = """
            DELETE FROM payment_idempotency_keys
            WHERE id IN (
                SELECT id FROM payment_idempotency_keys
                WHERE created_at < :before
                ORDER BY created_at
                LIMIT :limit
                FOR UPDATE SKIP LOCKED)
            """, nativeQuery = true)
    int deleteCreatedBefore(@Param("before") LocalDateTime before, @Param("limit") int limit);
}
