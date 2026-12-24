package com.sparta.springdeliverymini.lock;

import java.time.Duration;

// 여러 서버 중 하나만 작업을 실행하게 하는 락. 테스트에서 Redis 없이 바꿔 끼우려고 인터페이스로 뒀다
public interface DistributedLock {

    // 작업이 lockAtMostFor보다 오래 걸린 횟수.
    // 쓰는 쪽에서 기동할 때 0으로 등록해야 알림 규칙의 increase()가 첫 번째부터 잡는다
    String OVERRUN_METRIC = "distributed.lock.overrun";

    // 다른 서버가 락을 잡고 있으면 실행하지 않고 false.
    //
    // lockAtMostFor: 서버가 죽어도 이 시간이 지나면 풀린다. 작업 시간보다 짧으면 실행 중에 풀린다.
    // lockAtLeastFor: 작업이 빨리 끝나도 유지하는 시간. 시계가 느린 서버가 이미 끝난 작업을 다시 실행하지 않게 한다.
    //
    // 락 상태를 알 수 없으면 실행하지 않고 LockUnavailableException을 던진다.
    boolean executeIfAcquired(String name, Duration lockAtMostFor, Duration lockAtLeastFor, Runnable task);
}
