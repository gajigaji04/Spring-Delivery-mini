package com.sparta.springdeliverymini.entity;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.temporal.ChronoUnit;

// 정산 조회 기간. from과 to를 모두 포함하고, 시각은 [from 00:00, to 다음 날 00:00)으로 바꾼다.
// 끝을 23:59:59로 잡으면 소수점 초가 빠진다.
// 자정을 넘겨 커밋되는 배달완료를 기다리느라 하루치는 다음 날 01:00에 확정된다. 한 번에 최대 31일.
public record SettlementPeriod(LocalDate from, LocalDate to) {

    public static final LocalTime CONFIRM_TIME = LocalTime.of(1, 0);
    public static final int MAX_DAYS = 31;

    // 규칙에 맞지 않으면 IllegalArgumentException. Service가 400으로 바꾼다
    public static SettlementPeriod of(LocalDate from, LocalDate to, LocalDateTime now) {
        SettlementPeriod period = range(from, to);
        LocalDate lastConfirmed = lastConfirmedDate(now);
        if (to.isAfter(lastConfirmed)) {
            throw new IllegalArgumentException(
                    "아직 확정되지 않은 날짜가 포함되어 있습니다. " + lastConfirmed + "까지 조회할 수 있습니다.");
        }
        return period;
    }

    // 일 정산 기록 조회용. 기록은 집계가 끝난 날짜에만 있어 확정 여부는 보지 않는다
    public static SettlementPeriod range(LocalDate from, LocalDate to) {
        if (from.isAfter(to)) {
            throw new IllegalArgumentException("시작일은 종료일보다 늦을 수 없습니다.");
        }
        if (ChronoUnit.DAYS.between(from, to) + 1 > MAX_DAYS) {
            throw new IllegalArgumentException("정산 조회 기간은 최대 " + MAX_DAYS + "일입니다.");
        }
        return new SettlementPeriod(from, to);
    }

    // 예: 11월 6일 01:00이 지나면 11월 5일, 00:30이면 11월 4일
    public static LocalDate lastConfirmedDate(LocalDateTime now) {
        LocalDate yesterday = now.toLocalDate().minusDays(1);
        return now.toLocalTime().isBefore(CONFIRM_TIME) ? yesterday.minusDays(1) : yesterday;
    }

    public LocalDateTime start() {
        return from.atStartOfDay();
    }

    // 종료일 다음 날 00:00 (미포함)
    public LocalDateTime end() {
        return to.plusDays(1).atStartOfDay();
    }
}
