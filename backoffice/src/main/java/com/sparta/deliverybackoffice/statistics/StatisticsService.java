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

    // 기존 앱과 DB를 함께 쓰므로 전체 주문을 읽는 조회를 막는다
    static final int MAX_DAYS = 90;
    static final int TOP_STORES = 10;

    private final StatisticsMapper mapper;
    private final DemoScope demoScope;

    public StatisticsService(StatisticsMapper mapper, DemoScope demoScope) {
        this.mapper = mapper;
        this.demoScope = demoScope;
    }

    // 조회 3번 사이에 결제가 들어오면 합계와 매장별 금액이 어긋나므로 같은 시점을 보게 한다
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public SalesStatistics getSales(LocalDate from, LocalDate to, String admin) throws Exception {
        // PostgreSQL이 다룰 수 없는 날짜가 500이 되지 않게 한다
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
