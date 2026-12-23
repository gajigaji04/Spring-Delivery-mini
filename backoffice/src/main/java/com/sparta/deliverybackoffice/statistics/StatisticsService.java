package com.sparta.deliverybackoffice.statistics;

import com.sparta.deliverybackoffice.auth.DemoScope;
import org.egovframe.rte.fdl.cmmn.EgovAbstractServiceImpl;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.List;

@Service
public class StatisticsService extends EgovAbstractServiceImpl {

    // 기간 제한이 없으면 전체 주문을 훑는 조회가 기존 앱과 같은 DB에 부담을 줌
    static final int MAX_DAYS = 90;
    static final int TOP_STORES = 10;

    private final StatisticsMapper mapper;
    private final DemoScope demoScope;

    public StatisticsService(StatisticsMapper mapper, DemoScope demoScope) {
        this.mapper = mapper;
        this.demoScope = demoScope;
    }

    // REPEATABLE_READ: 조회 3번이 같은 시점을 보게 함 — 사이에 결제가 들어오면 합계와 매장별 금액이 어긋남
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public SalesStatistics getSales(LocalDate from, LocalDate to, String admin) throws Exception {
        // 연도 범위: PostgreSQL이 다룰 수 없는 날짜가 500이 되지 않도록
        if (from.isAfter(to) || from.getYear() < 2000 || to.getYear() > 9998
                || ChronoUnit.DAYS.between(from, to) >= MAX_DAYS) {
            throw processException("statistics.period.invalid", new String[]{String.valueOf(MAX_DAYS)});
        }
        LocalDate until = to.plusDays(1);
        String owner = demoScope.visibleOwner(admin);
        List<DailySales> daily = mapper.findDailySales(from, until, owner);
        return new SalesStatistics(from, to, SalesStatistics.Summary.of(daily), daily,
                mapper.countOrdersByStatus(from, until, owner), mapper.findTopStores(from, until, owner, TOP_STORES));
    }
}
