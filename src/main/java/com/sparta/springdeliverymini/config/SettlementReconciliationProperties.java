package com.sparta.springdeliverymini.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;

// application.yml의 settlement.reconciliation.* — 정산 대사 (service.SettlementReconciliationService, V34)
// closing-delay는 일 정산 집계(01:10)가 끝난 뒤여야 함 — 이르면 아직 집계 전인 날짜가 "정산 누락"으로 보임
@ConfigurationProperties(prefix = "settlement.reconciliation")
public record SettlementReconciliationProperties(boolean enabled, Duration fixedDelay, Duration closingDelay,
                                                 int catchUpDays, Duration lockAtMostFor) {

    public SettlementReconciliationProperties {
        for (Duration value : new Duration[]{fixedDelay, closingDelay, lockAtMostFor}) {
            if (value == null || value.isNegative() || value.isZero()) {
                throw new IllegalArgumentException("settlement.reconciliation의 시간 값은 0보다 커야 합니다.");
            }
        }
        if (closingDelay.compareTo(Duration.ofHours(1)) <= 0 || catchUpDays < 1) {
            throw new IllegalArgumentException(
                    "settlement.reconciliation.closing-delay는 정산 확정 시각(1시간)보다 길고 catch-up-days는 1 이상이어야 합니다.");
        }
    }

    // 지금 대사할 수 있는 가장 최근 날짜
    public LocalDate lastClosedDate(LocalDateTime now) {
        return now.minus(closingDelay).toLocalDate().minusDays(1);
    }
}
