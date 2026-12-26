package com.sparta.springdeliverymini.scheduler;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.core.annotation.Order;
import org.springframework.scheduling.TaskScheduler;
import org.springframework.stereotype.Component;

import java.time.Clock;

// 기동이 끝나면 일 정산 집계를 한 번 실행한다. 무료 배포는 01:10에 절전이면 집계가 돌지 않아, 깨어날 때 빠진 날을 채운다.
// 정산이 이미 있으면 건너뛰고 중복은 DB UNIQUE가 막으므로 기동할 때마다 실행해도 된다.
// 첫 요청이 집계를 기다리지 않도록 cron과 같은 스케줄러 스레드에서 실행한다
@Slf4j
@Component
@ConditionalOnProperty(prefix = "settlement.scheduler", name = {"enabled", "run-on-startup"}, havingValue = "true")
@RequiredArgsConstructor
public class SettlementStartupCatchUp {

    // 분산 락에 Redis가 필요해 연결 예열(config.RedisWarmup)보다 늦어야 한다
    public static final int ORDER = 100;

    private final SettlementScheduler settlementScheduler;
    private final TaskScheduler taskScheduler;
    private final Clock clock;

    @EventListener(ApplicationReadyEvent.class)
    @Order(ORDER)
    public void catchUp() {
        log.info("기동 후 일 정산 보충 집계 예약");
        taskScheduler.schedule(settlementScheduler::aggregateDailySettlements, clock.instant());
    }
}
