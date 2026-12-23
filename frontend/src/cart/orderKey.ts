/**
 * 주문 생성 중복 방지 키 (V28) — 응답을 못 받은 채(서버 깨우는 중·시간 초과·새로고침) 다시 눌러도 주문이 한 건만 생기도록
 * 같은 내용의 주문이면 같은 키를 다시 보냄. 내용이 바뀌면 다른 주문이므로 새 키(같은 키면 서버가 422로 거절)
 * 주문에 성공하면 지움 → 같은 메뉴를 또 주문하는 것은 새 주문
 */
const STORAGE_KEY = 'order-key';
/** 오래전에 끊긴 시도의 키로 새 주문을 하면 예전 주문이 돌아오므로 시간이 지나면 버림 */
export const ORDER_KEY_TTL_MS = 30 * 60_000;

type KeyStorage = Pick<Storage, 'getItem' | 'setItem' | 'removeItem'>;

/** content는 주문 요청 그대로 — 주소 원문을 저장소에 남기지 않도록 해시로 비교 */
export async function orderKeyFor(
  content: unknown,
  storage: () => KeyStorage = () => sessionStorage,
  now = Date.now(),
): Promise<string> {
  const hash = await sha256(JSON.stringify(content));
  try {
    const saved = JSON.parse(storage().getItem(STORAGE_KEY) ?? 'null');
    if (saved?.hash === hash && typeof saved.key === 'string' && now - saved.at < ORDER_KEY_TTL_MS) return saved.key;
  } catch {
    // 저장소를 못 쓰거나 값이 깨짐 — 새 키로
  }
  const key = crypto.randomUUID();
  try {
    storage().setItem(STORAGE_KEY, JSON.stringify({ hash, key, at: now }));
  } catch {
    // 저장소를 못 쓰는 환경 — 이번 요청만 보호됨
  }
  return key;
}

export function forgetOrderKey(storage: () => KeyStorage = () => sessionStorage): void {
  try {
    storage().removeItem(STORAGE_KEY);
  } catch {
    // 지울 것도 없음
  }
}

/**
 * 주문 요청 — 성공하면 키를 지움
 * 이미 만든 주문이 돌아왔는데 그 사이 취소됐다면, 고객이 취소한 뒤 같은 메뉴를 다시 주문한 것 → 새 키로 새 주문
 */
export async function placeOrder<T extends { status: string }>(
  content: unknown,
  create: (idempotencyKey: string) => Promise<T>,
  storage: () => KeyStorage = () => sessionStorage,
): Promise<T> {
  let order = await create(await orderKeyFor(content, storage));
  if (order.status === 'ORDER_CANCELLED') {
    forgetOrderKey(storage);
    order = await create(await orderKeyFor(content, storage));
  }
  forgetOrderKey(storage);
  return order;
}

async function sha256(text: string): Promise<string> {
  const digest = await crypto.subtle.digest('SHA-256', new TextEncoder().encode(text));
  return Array.from(new Uint8Array(digest), (b) => b.toString(16).padStart(2, '0')).join('');
}
