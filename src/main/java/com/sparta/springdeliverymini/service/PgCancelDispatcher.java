package com.sparta.springdeliverymini.service;

import com.sparta.springdeliverymini.service.PgCancelService.PgCancelRequested;
import jakarta.annotation.PreDestroy;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

// 취소 요청이 커밋되면 전용 스레드에서 바로 한 번 시도한다.
// 커밋 후 콜백은 아직 DB 커넥션을 쥐고 있어서, 거기서 토스를 기다리면 커넥션 풀이 마를 수 있다.
// 대기열이 넘치거나 서버가 꺼져도 요청은 DB에 남아 주기 작업이 처리한다.
@Slf4j
@Component
public class PgCancelDispatcher {

    private static final int THREADS = 4; // 커넥션 풀(무료 배포 5)보다 적게
    private static final int QUEUE_CAPACITY = 200;

    private final PgCancelProcessor processor;
    private final ThreadPoolExecutor executor;
    private final AtomicInteger pending = new AtomicInteger();

    public PgCancelDispatcher(PgCancelProcessor processor) {
        this.processor = processor;
        this.executor = new ThreadPoolExecutor(THREADS, THREADS, 0L, TimeUnit.MILLISECONDS,
                new ArrayBlockingQueue<>(QUEUE_CAPACITY),
                r -> {
                    Thread t = new Thread(r, "pg-cancel-now");
                    t.setDaemon(true);
                    return t;
                },
                (r, pool) -> {
                    pending.decrementAndGet();
                    log.warn("PG 취소 즉시 시도 대기열이 가득 참. 주기 작업이 처리");
                });
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onRequested(PgCancelRequested event) {
        pending.incrementAndGet();
        executor.execute(() -> {
            try {
                processor.processNow(event.requestId());
            } catch (RuntimeException e) {
                log.warn("PG 취소 즉시 시도 실패. 주기 작업이 다시 시도 requestId={}", event.requestId(), e);
            } finally {
                pending.decrementAndGet();
            }
        });
    }

    // 테스트에서 끝나기를 기다릴 때 쓴다
    int pending() {
        return pending.get();
    }

    @PreDestroy
    void shutdown() throws InterruptedException {
        executor.shutdown();
        if (!executor.awaitTermination(10, TimeUnit.SECONDS)) {
            executor.shutdownNow();
        }
    }
}
