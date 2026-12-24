import type { CSSProperties } from 'react';

/** API에 이미지가 없어 매장 이름의 첫 글자로 만든 기본 커버. 알아보기 쉽도록 같은 매장은 항상 같은 색을 쓴다 */
const TONES = [
  { bg: 'var(--tomato-soft)', fg: 'var(--tomato-700)', dot: 'rgba(207, 62, 30, 0.14)' },
  { bg: 'var(--hold-bg)', fg: 'var(--hold-fg)', dot: 'rgba(138, 86, 0, 0.13)' },
  { bg: 'var(--done-bg)', fg: 'var(--done-fg)', dot: 'rgba(20, 107, 62, 0.12)' },
  { bg: 'var(--prog-bg)', fg: 'var(--prog-fg)', dot: 'rgba(11, 95, 132, 0.12)' },
  { bg: 'var(--oat-2)', fg: 'var(--ink)', dot: 'rgba(27, 26, 23, 0.1)' },
];

export function StoreCover({ id, name }: { id: number; name: string }) {
  const tone = TONES[Math.abs(id) % TONES.length];
  const initial = Array.from(name.trim())[0] ?? '?'; // 이모지·한글 조합도 한 글자로
  const style = { '--cover-bg': tone.bg, '--cover-fg': tone.fg, '--cover-dot': tone.dot } as CSSProperties;
  return (
    <div className="scover" style={style} aria-hidden="true">
      <span className="scover__initial">{initial}</span>
    </div>
  );
}
