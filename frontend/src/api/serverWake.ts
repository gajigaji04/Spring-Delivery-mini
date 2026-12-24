// 무료 호스팅은 한동안 요청이 없으면 서버를 재우고, 다시 뜨는 데 몇 분이 걸린다.
// 그동안 화면이 오류로 끝나지 않도록 가벼운 GET으로 서버가 응답할 때까지 확인한다.
//
// - 응답이 늦거나 실패하면 waking으로 바꿔 안내 배너를 띄우고, 간격을 늘려 가며 다시 확인한다.
// - giveUpAfterMs가 지나면 failed로 끝낸다. 다시 부르면 처음부터 확인한다.
// - 여러 요청이 동시에 와도 확인은 하나만 한다.

export type WakeState = 'idle' | 'waking' | 'ready' | 'failed';

export interface ServerWakeOptions {
  /** 서버가 응답하면 true, 연결에 실패하거나 502, 504면 false */
  probe: () => Promise<boolean>;
  /** 깨어 있는 서버에서 배너가 깜빡이지 않게 한다 */
  slowAfterMs?: number;
  /** 다시 확인하기 전 대기 시간 (마지막 값을 계속 사용) */
  retryDelaysMs?: number[];
  /** 이 시간이 지나도 응답이 없으면 포기 */
  giveUpAfterMs?: number;
  sleep?: (ms: number) => Promise<void>;
  now?: () => number;
}

export interface ServerWake {
  getState: () => WakeState;
  subscribe: (listener: () => void) => () => void;
  /** 이미 확인 중이면 그 결과를 함께 기다린다 */
  ensureAwake: () => Promise<boolean>;
  /** 확인 중일 때만 기다린다. API 요청을 보내기 전에 부른다 */
  whenSettled: () => Promise<void>;
}

const defaultSleep = (ms: number) => new Promise<void>((resolve) => setTimeout(resolve, ms));

export function createServerWake({
  probe,
  slowAfterMs = 2000,
  retryDelaysMs = [2000, 3000, 5000, 10000],
  // 로컬 측정(0.1 CPU) 최악 약 5분 + 여유
  giveUpAfterMs = 6 * 60 * 1000,
  sleep = defaultSleep,
  now = Date.now,
}: ServerWakeOptions): ServerWake {
  let state: WakeState = 'idle';
  let running: Promise<boolean> | null = null;
  const listeners = new Set<() => void>();

  const setState = (next: WakeState) => {
    if (state === next) return;
    state = next;
    listeners.forEach((l) => l());
  };

  const safeProbe = () => probe().catch(() => false);

  async function run(): Promise<boolean> {
    const startedAt = now();
    const slowTimer = setTimeout(() => setState('waking'), slowAfterMs);
    try {
      for (let attempt = 0; ; attempt++) {
        if (await safeProbe()) {
          setState('ready');
          return true;
        }
        setState('waking');
        if (now() - startedAt >= giveUpAfterMs) {
          setState('failed');
          return false;
        }
        await sleep(retryDelaysMs[Math.min(attempt, retryDelaysMs.length - 1)]);
      }
    } finally {
      clearTimeout(slowTimer);
    }
  }

  return {
    getState: () => state,
    subscribe: (listener) => {
      listeners.add(listener);
      return () => listeners.delete(listener);
    },
    ensureAwake: () => {
      if (!running) {
        running = run().finally(() => {
          running = null;
        });
      }
      return running;
    },
    whenSettled: async () => {
      if (running) await running;
    },
  };
}

/** 서버가 자고 있을 때 프록시가 주는 응답 */
export function isGatewayFailure(status: number): boolean {
  return status === 502 || status === 504;
}
