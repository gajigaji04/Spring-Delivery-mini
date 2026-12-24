import type { Menu } from '../api/types';

export interface StoredCartLine {
  menu: Menu;
  quantity: number;
}

/** 테스트에서 가짜 저장소를 넣을 수 있게 한다 */
export type CartStorage = Pick<Storage, 'getItem' | 'setItem' | 'removeItem'>;

// 계정을 바꿔도 섞이지 않도록 회원별로 나눈다. 저장 형식이 바뀌면 v1을 올린다
export function cartKey(userId: number): string {
  return `cart:v1:${userId}`;
}

function isLine(value: unknown): value is StoredCartLine {
  if (typeof value !== 'object' || value == null) return false;
  const { menu, quantity } = value as { menu?: Partial<Menu>; quantity?: unknown };
  return (
    typeof menu === 'object' &&
    menu != null &&
    typeof menu.id === 'number' &&
    typeof menu.storeId === 'number' &&
    typeof menu.price === 'number' &&
    typeof menu.name === 'string' &&
    typeof quantity === 'number' &&
    Number.isInteger(quantity) &&
    quantity > 0
  );
}

/** 없거나 형식이 다르면 빈 장바구니 */
export function loadCart(storage: CartStorage | null, userId: number | null): StoredCartLine[] {
  if (!storage || userId == null) return [];
  try {
    const raw = storage.getItem(cartKey(userId));
    if (!raw) return [];
    const parsed: unknown = JSON.parse(raw);
    if (!Array.isArray(parsed) || !parsed.every(isLine)) return [];
    // 여러 매장이 섞여 있으면 손댄 값으로 보고 버린다
    return parsed.every((l) => l.menu.storeId === parsed[0].menu.storeId) ? parsed : [];
  } catch {
    return [];
  }
}

/** 비었으면 키를 지운다 */
export function saveCart(storage: CartStorage | null, userId: number | null, lines: StoredCartLine[]): void {
  if (!storage || userId == null) return;
  try {
    if (lines.length === 0) storage.removeItem(cartKey(userId));
    else storage.setItem(cartKey(userId), JSON.stringify(lines));
  } catch {
    // 저장하지 못하면 새로고침할 때 비는 것으로 끝난다
  }
}

/** 사생활 보호 모드에서는 접근만 해도 예외가 날 수 있다 */
export function browserCartStorage(): CartStorage | null {
  try {
    return window.localStorage;
  } catch {
    return null;
  }
}
