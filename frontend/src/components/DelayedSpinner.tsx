import { useEffect, useState } from 'react';

/** 금방 끝나는 로딩에 표시가 깜빡이면 더 느리게 느껴지므로 0.4초 뒤에 보여 준다 */
export function DelayedSpinner({ delayMs = 400 }: { delayMs?: number }) {
  const [visible, setVisible] = useState(false);
  useEffect(() => {
    const t = setTimeout(() => setVisible(true), delayMs);
    return () => clearTimeout(t);
  }, [delayMs]);
  if (!visible) return null;
  return (
    <div className="spinner" role="status" aria-live="polite">
      <span className="spinner__dot" aria-hidden="true" />
      불러오는 중…
    </div>
  );
}
