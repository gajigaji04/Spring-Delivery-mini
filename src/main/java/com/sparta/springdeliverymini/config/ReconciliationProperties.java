package com.sparta.springdeliverymini.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;

// toss.payments.reconciliation.*
//
// fixed-delay: 아직 대사하지 않은 날짜가 있는지 확인하는 주기. 정해진 시각에 한 번만 돌면 그때 서버가 자고 있을 경우 그날을 놓친다.
// closing-delay: 자정 직전 결제의 복구와 취소가 끝나도록 이만큼 기다렸다가 전날을 대사한다.
// page-size, max-pages: 하루 거래가 이 한도를 넘으면 일부만 비교하지 않고 실패로 끝낸다.
// query-timeout: 토스 권고는 60초 이상
@ConfigurationProperties(prefix = "toss.payments.reconciliation")
public record ReconciliationProperties(boolean enabled, Duration fixedDelay, Duration closingDelay, int catchUpDays,
                                       int pageSize, int maxPages, Duration queryTimeout, Duration lockAtMostFor) {

    public ReconciliationProperties {
        for (Duration value : new Duration[]{fixedDelay, closingDelay, queryTimeout, lockAtMostFor}) {
            if (value == null || value.isNegative() || value.isZero()) {
                throw new IllegalArgumentException("toss.payments.reconciliation의 시간 값은 0보다 커야 합니다.");
            }
        }
        if (catchUpDays < 1 || pageSize < 1 || pageSize > 5000 || maxPages < 1) {
            throw new IllegalArgumentException(
                    "toss.payments.reconciliation.catch-up-days·max-pages는 1 이상, page-size는 1~5000이어야 합니다.");
        }
    }

    public LocalDate lastClosedDate(LocalDateTime now) {
        return now.minus(closingDelay).toLocalDate().minusDays(1);
    }
}
