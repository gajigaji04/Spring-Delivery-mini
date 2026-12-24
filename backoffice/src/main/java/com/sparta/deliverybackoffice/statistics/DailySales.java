package com.sparta.deliverybackoffice.statistics;

import java.time.LocalDate;

// 필드 순서는 StatisticsMapper.xml의 SELECT와 같아야 한다.
// feeAmount는 환불로 취소된 수수료를 뺀 값이라 음수일 수 있다
public record DailySales(LocalDate date, long paymentCount, long salesAmount, long refundAmount, long feeAmount) {
}
