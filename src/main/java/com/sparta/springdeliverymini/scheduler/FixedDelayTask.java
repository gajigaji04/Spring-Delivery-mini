package com.sparta.springdeliverymini.scheduler;

import lombok.extern.slf4j.Slf4j;
import org.springframework.context.SmartLifecycle;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;

import java.time.Duration;
import java.util.concurrent.ScheduledFuture;

// 전용 스레드 하나로 작업을 반복한다. @Scheduled를 쓰면 정산 스케줄러를 끈 서버에서 함께 멈춘다.
// 예외가 나도 다음 주기에 다시 실행한다
@Slf4j
public class FixedDelayTask implements SmartLifecycle {

    private final String name;
    private final Duration fixedDelay;
    private final Runnable task;
    private final ThreadPoolTaskScheduler taskScheduler;
    private volatile ScheduledFuture<?> scheduled;

    public FixedDelayTask(String name, Duration fixedDelay, Runnable task) {
        this.name = name;
        this.fixedDelay = fixedDelay;
        this.task = task;
        this.taskScheduler = new ThreadPoolTaskScheduler();
        this.taskScheduler.setPoolSize(1); // 한 서버에서 같은 작업이 겹쳐 실행되지 않게 한다
        this.taskScheduler.setThreadNamePrefix(name + "-");
        this.taskScheduler.setWaitForTasksToCompleteOnShutdown(true);
        this.taskScheduler.setAwaitTerminationSeconds(10);
    }

    @Override
    public void start() {
        taskScheduler.initialize();
        scheduled = taskScheduler.scheduleWithFixedDelay(this::run, fixedDelay);
        log.info("주기 작업 시작 name={}, fixedDelay={}", name, fixedDelay);
    }

    @Override
    public void stop() {
        ScheduledFuture<?> current = scheduled;
        if (current != null) {
            current.cancel(false);
        }
        taskScheduler.shutdown();
        scheduled = null;
    }

    @Override
    public boolean isRunning() {
        return scheduled != null;
    }

    private void run() {
        try {
            task.run();
        } catch (RuntimeException e) {
            log.error("주기 작업 실행 실패 — 다음 주기에 다시 시도 name={}", name, e);
        }
    }
}
