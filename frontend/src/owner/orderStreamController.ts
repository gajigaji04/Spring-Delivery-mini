import type { OwnerOrderEvent } from '../api/types';
import type { StreamHandlers } from '../api/orderStream';

/* 실시간 주문 알림의 재연결과 끊김을 관리한다. 가짜 타이머로 테스트할 수 있도록 React와 나눴다.
   
   - connecting: 연결하는 중
   - live: 연결됨
   - polling: 계속 실패해 목록을 주기적으로 다시 받는 중. 재연결도 계속 시도한다
   - stopped: 권한이 없는 경우처럼 다시 시도해도 같은 오류라 멈춤
   
   끊긴 동안 온 주문은 다시 오지 않으므로 연결되면 onResync로 목록을 다시 받는다. */

export type StreamStatus = 'connecting' | 'live' | 'polling' | 'stopped';

export interface StreamControllerOptions {
  connect: (signal: AbortSignal, handlers: StreamHandlers) => Promise<void>;
  isFatal: (error: unknown) => boolean;
  onStatus: (status: StreamStatus) => void;
  onEvent: (event: OwnerOrderEvent) => void;
  /** polling일 때 pollIntervalMs마다 부른다. 바뀐 직후에도 한 번 부른다 */
  onPoll: () => void;
  /** 다시 연결됐을 때 놓친 주문을 맞춘다 */
  onResync: () => void;
  /** 실패할수록 길어지고 마지막 값에서 멈춘다 */
  backoffMs?: number[];
  /** 연속 실패가 이 횟수에 닿으면 주기 조회로 전환 */
  failuresBeforePolling?: number;
  pollIntervalMs?: number;
  /** 이 시간 동안 아무것도 오지 않으면(서버 하트비트 25초) 끊긴 것으로 보고 다시 연결 */
  idleTimeoutMs?: number;
  /** 서버가 재시작했을 때 모든 탭이 동시에 연결하지 않도록 흩뜨린다 */
  random?: () => number;
}

const DEFAULT_BACKOFF = [1_000, 2_000, 5_000, 10_000, 30_000];

export class OrderStreamController {
  private readonly o: Required<StreamControllerOptions>;
  private status: StreamStatus | null = null;
  private failures = 0;
  private needResync = false;
  private stopped = true;
  private abort: AbortController | null = null;
  private retryTimer: ReturnType<typeof setTimeout> | undefined;
  private idleTimer: ReturnType<typeof setTimeout> | undefined;
  private pollTimer: ReturnType<typeof setInterval> | undefined;

  constructor(options: StreamControllerOptions) {
    this.o = {
      backoffMs: DEFAULT_BACKOFF,
      failuresBeforePolling: 3,
      pollIntervalMs: 30_000,
      idleTimeoutMs: 60_000,
      random: Math.random,
      ...options,
    };
  }

  start(): void {
    if (!this.stopped) return;
    this.stopped = false;
    this.failures = 0;
    this.needResync = false;
    this.attempt();
  }

  stop(): void {
    this.stopped = true;
    this.abort?.abort();
    this.abort = null;
    clearTimeout(this.retryTimer);
    clearTimeout(this.idleTimer);
    this.stopPolling();
  }

  private get polling(): boolean {
    return this.pollTimer !== undefined;
  }

  private setStatus(status: StreamStatus): void {
    if (this.status === status) return;
    this.status = status;
    this.o.onStatus(status);
  }

  private attempt(): void {
    if (this.stopped) return;
    // 주기 조회 중이면 재연결을 시도하는 동안에도 화면에는 polling을 유지 (연결되면 live로)
    if (!this.polling) this.setStatus('connecting');
    const abort = new AbortController();
    this.abort = abort;
    let opened = false;

    this.o
      .connect(abort.signal, {
        onOpen: () => {
          if (abort !== this.abort) return;
          opened = true;
          this.failures = 0;
          this.stopPolling();
          this.setStatus('live');
          if (this.needResync) {
            this.needResync = false;
            this.o.onResync();
          }
        },
        onEvent: (event) => {
          if (abort === this.abort) this.o.onEvent(event);
        },
        onActivity: () => {
          if (abort === this.abort) this.armIdleTimer(abort);
        },
      })
      .then(
        () => this.onClosed(abort, opened, null),
        (error: unknown) => this.onClosed(abort, opened, error),
      );
    this.armIdleTimer(abort);
  }

  private onClosed(abort: AbortController, opened: boolean, error: unknown): void {
    // 내가 끊은 연결(stop·끊김 감지 후 교체)의 뒤늦은 결과는 무시
    if (this.stopped || abort !== this.abort) return;
    clearTimeout(this.idleTimer);
    this.needResync = true;

    if (error !== null && this.o.isFatal(error)) {
      this.stop();
      this.setStatus('stopped');
      return;
    }
    // 연결 유지 시간이 끝나 서버가 닫은 것이라 실패로 세지 않고 바로 다시 연결한다
    if (opened && error === null) {
      this.scheduleRetry(0);
      return;
    }
    this.failures += 1;
    if (this.failures >= this.o.failuresBeforePolling) this.startPolling();
    const base = this.o.backoffMs[Math.min(this.failures - 1, this.o.backoffMs.length - 1)];
    this.scheduleRetry(Math.round(base * (0.8 + 0.2 * this.o.random())));
  }

  private scheduleRetry(delayMs: number): void {
    if (!this.polling) this.setStatus('connecting');
    clearTimeout(this.retryTimer);
    this.retryTimer = setTimeout(() => this.attempt(), delayMs);
  }

  // 노트북 절전 등으로 조용히 끊기면 fetch는 오류 없이 계속 기다린다. 그래서 직접 끊고 실패로 처리한다
  private armIdleTimer(abort: AbortController): void {
    clearTimeout(this.idleTimer);
    this.idleTimer = setTimeout(() => {
      if (this.stopped || abort !== this.abort) return;
      const replaced = new AbortController(); // 이전 연결의 결과가 onClosed에서 무시되도록 먼저 교체
      this.abort = replaced;
      abort.abort();
      this.onClosed(replaced, false, new Error('실시간 연결 응답 없음'));
    }, this.o.idleTimeoutMs);
  }

  private startPolling(): void {
    if (this.polling) return;
    this.setStatus('polling');
    this.o.onPoll();
    this.pollTimer = setInterval(() => this.o.onPoll(), this.o.pollIntervalMs);
  }

  private stopPolling(): void {
    clearInterval(this.pollTimer);
    this.pollTimer = undefined;
  }
}
