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

// 취소 요청이 커밋되면 바로 1회 시도 — 고객 응답을 붙잡지 않도록 전용 스레드에서
//
// 왜 요청 스레드에서 하지 않나: 커밋 후 콜백이 도는 동안에도 끝난 트랜잭션의 커넥션은 아직 반환되지 않음.
// 거기서 토스를 부르면 최대 15초 동안 커넥션을 쥐고, 결과를 저장하려고 커넥션을 하나 더 얻어야 해서
// 취소가 풀 크기만큼 몰리면 서로 기다릴 수 있음 (커넥션 점유는 TossPaymentIntegrationTest로 확인)
//
// 대기열은 메모리에만 있음 — 가득 차거나 서버가 꺼져도 pg_cancel_requests에 남아 주기 작업(processDue)이 처리
@Slf4j
@Component
public class PgCancelDispatcher {

    private static final int THREADS = 4; // 스레드마다 저장할 때 커넥션 1개 — 풀(10, 무료 배포 5)을 다 쓰지 않도록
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
                    log.warn("PG 취소 즉시 시도 대기열이 가득 참 — 주기 작업이 처리");
                });
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onRequested(PgCancelRequested event) {
        pending.incrementAndGet();
        executor.execute(() -> {
            try {
                processor.processNow(event.requestId());
            } catch (RuntimeException e) {
                log.warn("PG 취소 즉시 시도 실패 — 주기 작업이 다시 시도 requestId={}", event.requestId(), e);
            } finally {
                pending.decrementAndGet();
            }
        });
    }

    // 아직 끝나지 않은 즉시 시도 수 — 테스트가 끝나기를 기다릴 때 씀
    int pending() {
        return pending.get();
    }

    // 진행 중인 취소를 잠깐 기다림. 끝나지 않은 요청은 임대 시간이 지나면 주기 작업이 토스 잔액부터 확인하고 이어서 처리
    @PreDestroy
    void shutdown() throws InterruptedException {
        executor.shutdown();
        if (!executor.awaitTermination(10, TimeUnit.SECONDS)) {
            executor.shutdownNow();
        }
    }
}
