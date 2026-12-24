package com.sparta.springdeliverymini.repository;

import com.sparta.springdeliverymini.entity.SettlementRefund;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;

public interface SettlementRefundRepository extends JpaRepository<SettlementRefund, Long> {

    List<SettlementRefund> findAllBySettlementId(Long settlementId);

    // 응답에 결제와 주문 정보가 들어가므로 함께 조회한다
    @Query("""
            SELECT r FROM SettlementRefund r
            JOIN FETCH r.paymentRefund pr
            JOIN FETCH r.payment p
            JOIN FETCH p.order
            WHERE r.settlement.id = :settlementId
            ORDER BY pr.refundedAt, pr.id
            """)
    List<SettlementRefund> findDeductionsWithPayment(@Param("settlementId") Long settlementId);
}
