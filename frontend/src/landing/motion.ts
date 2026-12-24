import { useEffect, useRef, useState, type RefObject } from 'react';

/**
 * 한 화면 때문에 의존성을 늘리지 않도록 IntersectionObserver와 CSS만 쓴다.
 * 동작 줄이기 설정이면 처음부터 최종 상태로 보여 준다
 */

export function prefersReducedMotion(): boolean {
  return typeof window !== 'undefined' && window.matchMedia?.('(prefers-reduced-motion: reduce)').matches === true;
}

// 요소마다 만들지 않고 관찰자 하나를 함께 쓴다
type Listener = (visible: boolean) => void;
let observer: IntersectionObserver | null = null;
const listeners = new WeakMap<Element, Listener>();

function sharedObserver(): IntersectionObserver {
  observer ??= new IntersectionObserver(
    (entries) => {
      for (const entry of entries) {
        if (entry.isIntersecting) {
          listeners.get(entry.target)?.(true);
          observer?.unobserve(entry.target); // 한 번 나타나면 다시 숨기지 않는다
        }
      }
    },
    // 빈 자리가 보이지 않도록 화면에 조금 들어왔을 때 시작한다
    { rootMargin: '0px 0px -10% 0px', threshold: 0.12 },
  );
  return observer;
}

/** 요소가 화면에 들어왔는지 (한 번 true가 되면 유지) */
export function useInView<T extends Element>(): [RefObject<T | null>, boolean] {
  const ref = useRef<T>(null);
  const [visible, setVisible] = useState(() => prefersReducedMotion() || typeof IntersectionObserver === 'undefined');

  useEffect(() => {
    const el = ref.current;
    if (visible || !el) return;
    const io = sharedObserver();
    listeners.set(el, setVisible);
    io.observe(el);
    return () => {
      io.unobserve(el);
      listeners.delete(el);
    };
  }, [visible]);

  return [ref, visible];
}

/** start가 true가 되면 0부터 target까지 한 번 센다 */
export function useCountUp(target: number, start: boolean, durationMs = 1100): number {
  const [value, setValue] = useState(() => (prefersReducedMotion() ? target : 0));

  useEffect(() => {
    if (!start) return;
    if (prefersReducedMotion()) {
      setValue(target);
      return;
    }
    let frame = 0;
    const begin = performance.now();
    const tick = (now: number) => {
      const t = Math.min(1, (now - begin) / durationMs);
      setValue(Math.round(target * easeOutCubic(t)));
      if (t < 1) frame = requestAnimationFrame(tick);
    };
    frame = requestAnimationFrame(tick);
    return () => cancelAnimationFrame(frame);
  }, [start, target, durationMs]);

  return value;
}

export function easeOutCubic(t: number): number {
  return 1 - Math.pow(1 - t, 3);
}

/** index.html의 기본 title이 랜딩 문구라 떠날 때 이전 값으로 되돌리면 다른 화면에 남는다. 그래서 leaveTitle로 바꾼다 */
export function usePageMeta(title: string, description: string, leaveTitle: string): void {
  useEffect(() => {
    const meta = document.querySelector<HTMLMetaElement>('meta[name="description"]');
    const prevDescription = meta?.content;
    document.title = title;
    if (meta) meta.content = description;
    return () => {
      document.title = leaveTitle;
      if (meta && prevDescription !== undefined) meta.content = prevDescription;
    };
  }, [title, description, leaveTitle]);
}
