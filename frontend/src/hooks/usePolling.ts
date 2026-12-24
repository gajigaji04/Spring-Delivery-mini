import { useEffect, useRef } from 'react';

/** 탭이 숨겨져 있으면 무료 서버에 요청하지 않도록 건너뛰고, 다시 보이면 바로 한 번 실행한다 */
export function usePolling(active: boolean, intervalMs: number, tick: () => void): void {
  const tickRef = useRef(tick);
  tickRef.current = tick;

  useEffect(() => {
    if (!active) return;
    const run = () => {
      if (document.visibilityState === 'visible') tickRef.current();
    };
    const timer = window.setInterval(run, intervalMs);
    document.addEventListener('visibilitychange', run);
    return () => {
      window.clearInterval(timer);
      document.removeEventListener('visibilitychange', run);
    };
  }, [active, intervalMs]);
}
