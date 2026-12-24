package com.sparta.deliverybackoffice.statistics;

import com.sparta.deliverybackoffice.schema.OrderStatusCount;

import java.time.LocalDate;
import java.util.List;

// daily에는 결제가 없는 날도 0으로 들어간다
public record SalesStatistics(LocalDate from, LocalDate to, Summary summary, List<DailySales> daily,
                              List<OrderStatusCount> orderStatuses, List<StoreSales> topStores) {

    // 기간 전에 결제한 주문의 환불도 들어가므로 netSalesAmount는 음수일 수 있다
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
