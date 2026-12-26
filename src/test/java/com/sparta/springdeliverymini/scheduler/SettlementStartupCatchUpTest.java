package com.sparta.springdeliverymini.scheduler;

import com.sparta.springdeliverymini.config.RedisWarmup;
import com.sparta.springdeliverymini.config.TimeConfig;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.core.annotation.Order;
import org.springframework.scheduling.TaskScheduler;

import java.time.Clock;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

class SettlementStartupCatchUpTest {

    private static final Instant NOW = Instant.parse("2026-12-25T16:48:00Z");

    private final SettlementScheduler settlementScheduler = mock(SettlementScheduler.class);
    private final TaskScheduler taskScheduler = mock(TaskScheduler.class);
    private final Clock clock = Clock.fixed(NOW, TimeConfig.ZONE);

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withBean(SettlementScheduler.class, () -> settlementScheduler)
            .withBean(TaskScheduler.class, () -> taskScheduler)
            .withBean(Clock.class, () -> clock)
            .withUserConfiguration(SettlementStartupCatchUp.class);

    @Test
    void 기동_스레드가_아니라_스케줄러_스레드에서_집계한다() {
        new SettlementStartupCatchUp(settlementScheduler, taskScheduler, clock).catchUp();

        ArgumentCaptor<Runnable> task = ArgumentCaptor.forClass(Runnable.class);
        verify(taskScheduler).schedule(task.capture(), eq(NOW));
        verifyNoInteractions(settlementScheduler);

        task.getValue().run();
        verify(settlementScheduler).aggregateDailySettlements();
    }

    @Test
    void 스케줄러와_기동_시_실행을_모두_켰을_때만_등록된다() {
        runner.withPropertyValues("settlement.scheduler.enabled=true", "settlement.scheduler.run-on-startup=true")
                .run(context -> assertThat(context).hasSingleBean(SettlementStartupCatchUp.class));
        runner.withPropertyValues("settlement.scheduler.enabled=true", "settlement.scheduler.run-on-startup=false")
                .run(context -> assertThat(context).doesNotHaveBean(SettlementStartupCatchUp.class));
        runner.withPropertyValues("settlement.scheduler.enabled=false", "settlement.scheduler.run-on-startup=true")
                .run(context -> assertThat(context).doesNotHaveBean(SettlementStartupCatchUp.class));
    }

    @Test
    void Redis_연결_예열이_끝난_뒤에_실행된다() throws NoSuchMethodException {
        int warmUp = RedisWarmup.class.getMethod("warmUp").getAnnotation(Order.class).value();
        int catchUp = SettlementStartupCatchUp.class.getMethod("catchUp").getAnnotation(Order.class).value();

        assertThat(warmUp).isLessThan(catchUp);
    }
}
