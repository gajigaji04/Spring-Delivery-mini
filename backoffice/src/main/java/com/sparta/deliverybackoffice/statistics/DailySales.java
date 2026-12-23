package com.sparta.deliverybackoffice.statistics;

import java.time.LocalDate;

// 필드 순서 = StatisticsMapper.xml의 SELECT 컬럼 순서 (MyBatis가 record 생성자에 순서대로 넣음)
// feeAmount: 환불로 취소된 수수료를 뺀 값이라, 환불이 더 많은 날은 음수일 수 있음
public record DailySales(LocalDate date, long paymentCount, long salesAmount, long refundAmount, long feeAmount) {
}
