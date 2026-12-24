package com.sparta.springdeliverymini.repository;

import com.sparta.springdeliverymini.entity.SettlementAggregationFailure;
import com.sparta.springdeliverymini.entity.SettlementAggregationFailureStatus;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

public interface SettlementAggregationFailureRepository extends JpaRepository<SettlementAggregationFailure, Long> {

    // 매장 행을 잠근 상태에서만 바꾼다
    Optional<SettlementAggregationFailure> findByStoreIdAndSettlementDate(Long storeId, LocalDate settlementDate);

    // 응답에 매장과 처리자 이름이 들어가므로 함께 조회한다
    @EntityGraph(attributePaths = {"store", "lastFailedBy", "resolvedBy"})
    List<SettlementAggregationFailure> findAllByOrderByLastFailedAtDescIdDesc();

    @EntityGraph(attributePaths = {"store", "lastFailedBy", "resolvedBy"})
    List<SettlementAggregationFailure> findAllByStatusOrderByLastFailedAtDescIdDesc(
            SettlementAggregationFailureStatus status);
}
