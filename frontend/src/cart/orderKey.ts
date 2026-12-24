/**
 * 응답을 받지 못하고 다시 눌러도 주문이 한 건만 생기도록 같은 내용이면 같은 키를 보낸다.
 * 주문에 성공하면 지우므로 같은 메뉴를 또 주문하면 새 주문이 된다
 */
const STORAGE_KEY = 'order-key';
/** 오래된 키로 주문하면 예전 주문이 돌아오므로 시간이 지나면 버린다 */
export const ORDER_KEY_TTL_MS = 30 * 60_000;

type KeyStorage = Pick<Storage, 'getItem' | 'setItem' | 'removeItem'>;

/** 주소 원문을 저장소에 남기지 않도록 해시로 비교한다 */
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
    // 저장소를 쓸 수 없거나 값이 깨졌으면 새 키를 만든다
  }
  const key = crypto.randomUUID();
  try {
    storage().setItem(STORAGE_KEY, JSON.stringify({ hash, key, at: now }));
  } catch {
    // 저장하지 못하면 이번 요청만 보호된다
  }
  return key;
}

export function forgetOrderKey(storage: () => KeyStorage = () => sessionStorage): void {
  try {
    storage().removeItem(STORAGE_KEY);
  } catch {
    // 저장소를 쓸 수 없으면 지울 것도 없다
  }
}

/** 돌아온 주문이 그 사이 취소됐다면 고객이 다시 주문한 것으로 보고 새 키로 주문한다 */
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
