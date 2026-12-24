package com.sparta.springdeliverymini.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;

// application.yml의 toss.payments.reconciliation.* — 토스 일 대사 (service.ReconciliationService, V33)
//
// - fixed-delay마다 "아직 대사하지 않은 날짜"가 있는지 확인해 실행
//   정해진 시각에 한 번 실행하지 않는 이유: 그 시각에 서버가 자고 있거나(무료 배포) Redis가 멈춰 있으면 그날을 통째로 놓침
// - closing-delay: 자정이 지나고 이만큼 뒤부터 전날을 대사 (자정 직전 결제의 복구·취소가 끝날 시간)
// - catch-up-days: 거슬러 확인하는 날짜 수
// - page-size·max-pages: 거래 조회 한 번의 건수(토스 최대 5000)와 하루 최대 조회 횟수. 넘으면 일부만 비교하지 않고 실패
// - query-timeout: 토스 문서 권고 60초 이상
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

    // 지금 대사할 수 있는 가장 최근 날짜
    public LocalDate lastClosedDate(LocalDateTime now) {
        return now.minus(closingDelay).toLocalDate().minusDays(1);
    }
}
