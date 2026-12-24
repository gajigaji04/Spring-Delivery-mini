package com.sparta.springdeliverymini.repository;

import com.sparta.springdeliverymini.entity.SettlementStatusHistory;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;

public interface SettlementStatusHistoryRepository extends JpaRepository<SettlementStatusHistory, Long> {

    // 응답에 처리자 이름이 들어가므로 함께 조회한다. 스케줄러가 집계한 이력은 처리자가 없어 LEFT JOIN을 쓴다
    @Query("""
            SELECT h FROM SettlementStatusHistory h
            LEFT JOIN FETCH h.actor
            WHERE h.settlement.id IN :settlementIds
            ORDER BY h.id
            """)
    List<SettlementStatusHistory> findAllWithActor(@Param("settlementIds") Collection<Long> settlementIds);
}
