/* 새 주문 알림 소리를 Web Audio로 만든다.
   브라우저는 사용자가 클릭하기 전에는 소리를 막으므로 버튼을 눌렀을 때 켠다. 새로고침하면 다시 눌러야 해서 켜짐 여부는 저장하지 않는다 */

type AudioContextCtor = typeof AudioContext;

let context: AudioContext | null = null;

function audioContextCtor(): AudioContextCtor | null {
  if (typeof window === 'undefined') return null;
  // 오래된 Safari는 접두사가 붙은 이름만 있다
  const w = window as unknown as { AudioContext?: AudioContextCtor; webkitAudioContext?: AudioContextCtor };
  return w.AudioContext ?? w.webkitAudioContext ?? null;
}

export function soundSupported(): boolean {
  return audioContextCtor() !== null;
}

function chime(ctx: AudioContext): void {
  const start = ctx.currentTime;
  [880, 1320].forEach((freq, i) => {
    const osc = ctx.createOscillator();
    const gain = ctx.createGain();
    const t = start + i * 0.18;
    osc.type = 'sine';
    osc.frequency.value = freq;
    // 잡음이 나지 않도록 소리를 짧게 올렸다가 내린다
    gain.gain.setValueAtTime(0, t);
    gain.gain.linearRampToValueAtTime(0.25, t + 0.02);
    gain.gain.exponentialRampToValueAtTime(0.001, t + 0.3);
    osc.connect(gain).connect(ctx.destination);
    osc.start(t);
    osc.stop(t + 0.32);
  });
}

/** 클릭 핸들러 안에서만 부른다. 브라우저가 막으면 false */
export async function enableSound(): Promise<boolean> {
  const Ctor = audioContextCtor();
  if (!Ctor) return false;
  context ??= new Ctor();
  try {
    await context.resume();
  } catch {
    return false;
  }
  if (context.state !== 'running') return false;
  chime(context);
  return true;
}

export function disableSound(): void {
  void context?.suspend();
}

/** 켜지 않았으면 아무것도 하지 않는다 */
export function playNewOrderSound(): void {
  if (context?.state === 'running') chime(context);
}
