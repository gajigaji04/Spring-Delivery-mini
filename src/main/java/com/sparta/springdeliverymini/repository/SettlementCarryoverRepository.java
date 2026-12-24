package com.sparta.springdeliverymini.repository;

import com.sparta.springdeliverymini.entity.SettlementCarryover;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface SettlementCarryoverRepository extends JpaRepository<SettlementCarryover, Long> {

    List<SettlementCarryover> findAllByToSettlementId(Long toSettlementId);

    // 이 정산이 이월받은 기록
    @Query("""
            SELECT c FROM SettlementCarryover c
            JOIN FETCH c.fromSettlement f
            WHERE c.toSettlement.id = :settlementId
            ORDER BY f.settlementDate, f.id
            """)
    List<SettlementCarryover> findCarriedIn(@Param("settlementId") Long settlementId);

    // 이 정산이 넘긴 이월분을 차감한 기록. 아직 차감하지 않았으면 비어 있다
    @Query("""
            SELECT c FROM SettlementCarryover c
            JOIN FETCH c.toSettlement
            WHERE c.fromSettlement.id = :settlementId
            """)
    Optional<SettlementCarryover> findCarriedOut(@Param("settlementId") Long settlementId);
}
