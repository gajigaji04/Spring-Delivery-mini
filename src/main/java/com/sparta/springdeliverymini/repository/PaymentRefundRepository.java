package com.sparta.springdeliverymini.repository;

import com.sparta.springdeliverymini.entity.PaymentRefund;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

public interface PaymentRefundRepository extends JpaRepository<PaymentRefund, Long> {

    // 날짜가 아니라 차감 기록이 없는지로 찾는다. 그래야 환불일 정산을 만든 뒤에 들어온 환불도 다음 정산에서 차감된다.
    // 환불보다 이른 날짜의 정산에서는 차감하지 않도록 end로 막는다
    @Query("""
            SELECT r FROM PaymentRefund r
            JOIN FETCH r.payment p
            JOIN FETCH p.order o
            WHERE o.store.id = :storeId
              AND r.refundedAt < :end
              AND NOT EXISTS (SELECT 1 FROM SettlementRefund s WHERE s.paymentRefund = r)
            ORDER BY r.refundedAt, r.id
            """)
    List<PaymentRefund> findUnsettledRefunds(@Param("storeId") Long storeId, @Param("end") LocalDateTime end);

    // 판매가 없는 날에도 환불을 차감할 정산을 만들어야 한다
    @Query("""
            SELECT DISTINCT o.store.id FROM PaymentRefund r
            JOIN r.payment p
            JOIN p.order o
            WHERE r.refundedAt < :end
              AND NOT EXISTS (SELECT 1 FROM SettlementRefund s WHERE s.paymentRefund = r)
            ORDER BY o.store.id
            """)
    List<Long> findUnsettledRefundStoreIds(@Param("end") LocalDateTime end);

    // 환불한 날 기준이라 실제로 차감한 정산과 다를 수 있다
    @Query("""
            SELECT r FROM PaymentRefund r
            JOIN FETCH r.payment p
            JOIN FETCH p.order o
            WHERE o.store.id = :storeId
              AND r.refundedAt >= :start
              AND r.refundedAt < :end
            ORDER BY r.refundedAt, r.id
            """)
    List<PaymentRefund> findRefundsInPeriod(@Param("storeId") Long storeId,
                                            @Param("start") LocalDateTime start,
                                            @Param("end") LocalDateTime end);

    List<PaymentRefund> findAllByPaymentIdOrderByIdAsc(Long paymentId);

    // 결제 행을 잠근 뒤에 불러야 동시에 온 같은 요청을 찾을 수 있다
    Optional<PaymentRefund> findByPaymentIdAndIdempotencyKey(Long paymentId, String idempotencyKey);
}
