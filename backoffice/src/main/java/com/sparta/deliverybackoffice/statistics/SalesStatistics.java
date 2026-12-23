package com.sparta.deliverybackoffice.statistics;

import com.sparta.deliverybackoffice.schema.OrderStatusCount;

import java.time.LocalDate;
import java.util.List;

// daily는 결제가 없는 날도 0으로 채워 기간의 모든 날짜를 담음
public record SalesStatistics(LocalDate from, LocalDate to, Summary summary, List<DailySales> daily,
                              List<OrderStatusCount> orderStatuses, List<StoreSales> topStores) {

    // netSalesAmount = 매출 - 환불. 기간 전 결제의 환불도 들어가므로 음수일 수 있음
    public record Summary(long paymentCount, long salesAmount, long refundAmount, long netSalesAmount,
                          long feeAmount) {

        static Summary of(List<DailySales> daily) {
            long sales = daily.stream().mapToLong(DailySales::salesAmount).sum();
            long refund = daily.stream().mapToLong(DailySales::refundAmount).sum();
            return new Summary(daily.stream().mapToLong(DailySales::paymentCount).sum(), sales, refund, sales - refund,
                    daily.stream().mapToLong(DailySales::feeAmount).sum());
        }
    }
}
