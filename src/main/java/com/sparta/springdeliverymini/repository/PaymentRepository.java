package com.sparta.springdeliverymini.repository;

import com.sparta.springdeliverymini.entity.Payment;
import com.sparta.springdeliverymini.entity.PaymentStatus;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Slice;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface PaymentRepository extends JpaRepository<Payment, Long> {
    // 최근 결제가 위. 데모 데이터는 지난 결제를 나중에 넣어서 id 순서와 결제 시각 순서가 다르다.
    // 결제 시각이 같으면 id로 갈라 페이지 사이에 중복이나 누락이 없게 한다
    Sort NEWEST_FIRST = Sort.by(Sort.Direction.DESC, "paidAt").and(Sort.by(Sort.Direction.DESC, "id"));

    // 취소된 주문은 다시 결제할 수 없으므로 상태와 관계없이 확인한다
    boolean existsByOrderId(Long orderId);

    Optional<Payment> findByOrderId(Long orderId);

    // 응답과 소유권 확인에 주문이 필요하다
    @Query("SELECT p FROM Payment p JOIN FETCH p.order WHERE p.id = :id")
    Optional<Payment> findWithOrderById(@Param("id") Long id);

    // 같은 결제 키의 승인 요청이 다시 왔을 때 처음 결과를 찾는다
    @Query("SELECT p FROM Payment p JOIN FETCH p.order WHERE p.pgPaymentKey = :paymentKey")
    Optional<Payment> findWithOrderByPgPaymentKey(@Param("paymentKey") String paymentKey);

    // 응답에 주문 상태가 들어가므로 주문을 함께 조회한다. 실행 계획은 docs/performance.md 10장
    @EntityGraph(attributePaths = "order")
    Slice<Payment> findAllByOrderUserId(Long userId, Pageable pageable);

    // 관리자 결제 목록
    @EntityGraph(attributePaths = {"order", "order.store"})
    Slice<Payment> findAllByStatusIn(Collection<PaymentStatus> statuses, Pageable pageable);

    // 조회한 뒤에 거르면 페이지마다 건수가 달라지므로 매장을 조건으로 넘긴다
    @EntityGraph(attributePaths = {"order", "order.store"})
    Slice<Payment> findAllByStatusInAndOrderStoreIdIn(Collection<PaymentStatus> statuses, Collection<Long> storeIds,
                                                      Pageable pageable);

    // 동시에 환불해도 한 번만 성공하도록 행을 잠근다. JOIN하면 주문 행까지 잠기므로 주문은 함께 조회하지 않는다
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT p FROM Payment p WHERE p.id = :id")
    Optional<Payment> findByIdForUpdate(@Param("id") Long id);

    // 배달완료 시각이 [start, end)인 결제. 나중에 환불된 결제도 넣어야 이미 집계한 날짜의 금액이 바뀌지 않는다.
    // 결제 상태를 추가하면 아래 조건도 확인해야 한다. PARTIALLY_REFUNDED를 빠뜨려 판매가 누락된 적이 있다
    @Query("""
            SELECT p FROM Payment p
            JOIN FETCH p.order o
            WHERE o.store.id = :storeId
              AND p.status IN (com.sparta.springdeliverymini.entity.PaymentStatus.COMPLETED,
                               com.sparta.springdeliverymini.entity.PaymentStatus.PARTIALLY_REFUNDED,
                               com.sparta.springdeliverymini.entity.PaymentStatus.REFUNDED)
              AND o.status = com.sparta.springdeliverymini.entity.OrderStatus.DELIVERY_COMPLETED
              AND o.deliveredAt >= :start
              AND o.deliveredAt < :end
            ORDER BY o.deliveredAt, p.id
            """)
    List<Payment> findSettlementTargets(
            @Param("storeId") Long storeId,
            @Param("start") LocalDateTime start,
            @Param("end") LocalDateTime end);

    // 조건은 findSettlementTargets와 같아야 한다
    @Query("""
            SELECT DISTINCT o.store.id FROM Payment p
            JOIN p.order o
            WHERE p.status IN (com.sparta.springdeliverymini.entity.PaymentStatus.COMPLETED,
                               com.sparta.springdeliverymini.entity.PaymentStatus.PARTIALLY_REFUNDED,
                               com.sparta.springdeliverymini.entity.PaymentStatus.REFUNDED)
              AND o.status = com.sparta.springdeliverymini.entity.OrderStatus.DELIVERY_COMPLETED
              AND o.deliveredAt >= :start
              AND o.deliveredAt < :end
            ORDER BY o.store.id
            """)
    List<Long> findSettlementStoreIds(
            @Param("start") LocalDateTime start,
            @Param("end") LocalDateTime end);

}
