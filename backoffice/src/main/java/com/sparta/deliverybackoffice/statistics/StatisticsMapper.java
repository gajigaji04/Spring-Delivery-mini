package com.sparta.deliverybackoffice.statistics;

import com.sparta.deliverybackoffice.schema.OrderStatusCount;
import org.apache.ibatis.annotations.Param;
import org.egovframe.rte.psl.dataaccess.mapper.EgovMapper;

import java.time.LocalDate;
import java.util.List;

// 기간은 [from, until) — until은 포함하지 않는 다음 날
// owner: 이 사장님의 매장만 집계, null이면 전체 (DemoScope.visibleOwner)
@EgovMapper("statisticsMapper")
public interface StatisticsMapper {

    List<DailySales> findDailySales(@Param("from") LocalDate from, @Param("until") LocalDate until,
                                    @Param("owner") String owner);

    // 기간 안에 "주문한" 건수를 지금 상태별로 — 결제하지 않은 주문도 포함
    List<OrderStatusCount> countOrdersByStatus(@Param("from") LocalDate from, @Param("until") LocalDate until,
                                               @Param("owner") String owner);

    List<StoreSales> findTopStores(@Param("from") LocalDate from, @Param("until") LocalDate until,
                                   @Param("owner") String owner, @Param("limit") int limit);
}
