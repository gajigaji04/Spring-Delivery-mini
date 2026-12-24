package com.sparta.springdeliverymini.repository;

import com.sparta.springdeliverymini.entity.Settlement;
import com.sparta.springdeliverymini.entity.SettlementStatus;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

// 내 정산 내역의 선택 조건을 조합하려고 JpaSpecificationExecutor를 쓴다. JPQL의 :param IS NULL은 PostgreSQL이 타입을 추론하지 못할 수 있다
public interface SettlementRepository extends JpaRepository<Settlement, Long>, JpaSpecificationExecutor<Settlement> {

    boolean existsByStoreIdAndSettlementDate(Long storeId, LocalDate settlementDate);

    Optional<Settlement> findByStoreIdAndSettlementDate(Long storeId, LocalDate settlementDate);

    // 응답에 매장 이름이 들어가므로 함께 조회한다
    @EntityGraph(attributePaths = "store")
    List<Settlement> findAllBySettlementDateOrderById(LocalDate settlementDate);

    @EntityGraph(attributePaths = "store")
    List<Settlement> findAllBySettlementDateAndStatusOrderById(LocalDate settlementDate, SettlementStatus status);

    // 하루에 매장 수만큼만 쌓이는 표라 인덱스 없이 MAX를 쓴다
    @Query("SELECT MAX(s.settlementDate) FROM Settlement s")
    Optional<LocalDate> findLatestSettlementDate();

    // 데모 관리자용
    @Query("SELECT MAX(s.settlementDate) FROM Settlement s WHERE s.store.id IN :storeIds")
    Optional<LocalDate> findLatestSettlementDateByStoreIds(@Param("storeIds") Collection<Long> storeIds);

    List<Settlement> findAllByStoreIdAndSettlementDateBetweenOrderBySettlementDate(
            Long storeId, LocalDate from, LocalDate to);

    List<Settlement> findAllByStoreIdAndSettlementDateBetweenAndStatusOrderBySettlementDate(
            Long storeId, LocalDate from, LocalDate to, SettlementStatus status);

    // 다른 매장의 정산이면 비어 있다
    Optional<Settlement> findByIdAndStoreId(Long id, Long storeId);

    // 동시에 지급해도 한 번만 처리되도록 행을 잠근다
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    // JOIN하면 매장 행까지 잠기므로 매장은 함께 조회하지 않는다
    @Query("SELECT s FROM Settlement s WHERE s.id = :id")
    Optional<Settlement> findByIdForUpdate(@Param("id") Long id);

    // 이월분은 더 뒤 날짜의 정산에서만 차감하므로 date보다 앞선 정산만 찾는다
    @Query("""
            SELECT s FROM Settlement s
            WHERE s.store.id = :storeId
              AND s.settlementDate < :date
              AND s.carriedOutAmount > 0
              AND NOT EXISTS (SELECT 1 FROM SettlementCarryover c WHERE c.fromSettlement = s)
            ORDER BY s.settlementDate, s.id
            """)
    List<Settlement> findUnsettledCarryovers(@Param("storeId") Long storeId, @Param("date") LocalDate date);
}
