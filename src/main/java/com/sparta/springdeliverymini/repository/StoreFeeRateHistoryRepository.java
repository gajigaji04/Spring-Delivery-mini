package com.sparta.springdeliverymini.repository;

import com.sparta.springdeliverymini.entity.StoreFeeRateHistory;
import org.springframework.data.jpa.repository.JpaRepository;

// 저장만 하고, 조회는 backoffice의 처리 이력에서 한다
public interface StoreFeeRateHistoryRepository extends JpaRepository<StoreFeeRateHistory, Long> {
}
