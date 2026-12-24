package com.sparta.springdeliverymini.repository;

import com.sparta.springdeliverymini.entity.PgCancelRequest;
import com.sparta.springdeliverymini.entity.PgCancelStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

public interface PgCancelRequestRepository extends JpaRepository<PgCancelRequest, Long> {

    // 다른 작업자가 잡은 행은 건너뛴다.
    // 잔액으로 이미 취소됐는지 판단하므로 같은 결제의 앞 요청이 끝나야 다음 요청을 가져간다. 앞 요청이 FAILED면 운영자가 처리할 때까지 멈춘다
    @Query(value = """
            SELECT * FROM pg_cancel_requests r
            WHERE r.status = 'PENDING' AND r.next_attempt_at <= :now
              AND NOT EXISTS (SELECT 1 FROM pg_cancel_requests e
                              WHERE e.payment_key = r.payment_key AND e.id < r.id AND e.status <> 'DONE')
            ORDER BY r.next_attempt_at, r.id
            LIMIT :limit
            FOR UPDATE SKIP LOCKED
            """, nativeQuery = true)
    List<PgCancelRequest> findDueForUpdate(@Param("now") LocalDateTime now, @Param("limit") int limit);

    // 커밋 직후 시도할 1건. 다른 작업자가 잡았으면 비어 있다
    @Query(value = """
            SELECT * FROM pg_cancel_requests r
            WHERE r.id = :id AND r.status = 'PENDING' AND r.next_attempt_at <= :now
              AND NOT EXISTS (SELECT 1 FROM pg_cancel_requests e
                              WHERE e.payment_key = r.payment_key AND e.id < r.id AND e.status <> 'DONE')
            FOR UPDATE SKIP LOCKED
            """, nativeQuery = true)
    Optional<PgCancelRequest> findDueByIdForUpdate(@Param("id") Long id, @Param("now") LocalDateTime now);

    // 환불 없는 전액 취소는 결제 키마다 한 건이다
    Optional<PgCancelRequest> findByPaymentKeyAndPaymentRefundIsNull(String paymentKey);

    List<PgCancelRequest> findAllByPaymentKeyOrderByIdAsc(String paymentKey);

    long countByStatus(PgCancelStatus status);
}
