package com.sparta.springdeliverymini.repository;

import com.sparta.springdeliverymini.entity.StoreFeeRateHistory;
import org.springframework.data.jpa.repository.JpaRepository;

// 매장 수수료율 변경 이력 (V29) — 조회 화면은 운영 관리 모듈(backoffice)의 처리 이력
public interface StoreFeeRateHistoryRepository extends JpaRepository<StoreFeeRateHistory, Long> {
}
