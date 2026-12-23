import { beforeEach, describe, expect, it } from 'vitest';
import { forgetOrderKey, ORDER_KEY_TTL_MS, orderKeyFor, placeOrder } from './orderKey';

const data = new Map<string, string>();
const storage = () => ({
  getItem: (k: string) => data.get(k) ?? null,
  setItem: (k: string, v: string) => void data.set(k, v),
  removeItem: (k: string) => void data.delete(k),
});
const order = { items: [{ menuId: 1, quantity: 2 }], roadAddress: '테스트로 1' };

describe('orderKey', () => {
  beforeEach(() => data.clear());

  it('같은 주문을 다시 보내면 같은 키, 내용이 바뀌면 새 키', async () => {
    const key = await orderKeyFor(order, storage);
    expect(key).toMatch(/^[A-Za-z0-9_-]{1,64}$/);
    expect(await orderKeyFor(order, storage)).toBe(key);
    expect(await orderKeyFor({ ...order, items: [{ menuId: 1, quantity: 3 }] }, storage)).not.toBe(key);
  });

  it('주문에 성공해 지웠거나 30분이 지나면 새 키', async () => {
    const key = await orderKeyFor(order, storage, 0);
    expect(await orderKeyFor(order, storage, ORDER_KEY_TTL_MS - 1)).toBe(key);
    const later = await orderKeyFor(order, storage, ORDER_KEY_TTL_MS);
    expect(later).not.toBe(key);
    forgetOrderKey(storage);
    expect(await orderKeyFor(order, storage, ORDER_KEY_TTL_MS)).not.toBe(later);
  });

  it('응답을 못 받으면 다음 시도에 같은 키를 보내고, 성공한 뒤에는 새 키', async () => {
    const keys: string[] = [];
    let fail = true;
    const create = async (key: string) => {
      keys.push(key);
      if (fail) throw new Error('network');
      return { status: 'ORDER_REQUEST' };
    };
    await expect(placeOrder(order, create, storage)).rejects.toThrow('network');
    fail = false;
    await placeOrder(order, create, storage);
    await placeOrder(order, create, storage);
    expect(keys[1]).toBe(keys[0]);
    expect(keys[2]).not.toBe(keys[0]);
  });

  it('돌아온 주문이 이미 취소됐으면 새 키로 한 번 더 주문한다', async () => {
    const keys: string[] = [];
    const result = await placeOrder(
      order,
      async (key) => ({ status: keys.push(key) === 1 ? 'ORDER_CANCELLED' : 'ORDER_REQUEST' }),
      storage,
    );
    expect(result.status).toBe('ORDER_REQUEST');
    expect(new Set(keys).size).toBe(2);
  });

  it('주소 원문을 저장하지 않고, 저장소가 막혀 있거나 값이 깨져도 키를 만든다', async () => {
    await orderKeyFor(order, storage);
    expect([...data.values()].join()).not.toContain('테스트로');
    data.set('order-key', '{깨짐');
    expect(await orderKeyFor(order, storage)).toBeTruthy();
    const blocked = () => {
      throw new Error('blocked');
    };
    expect(await orderKeyFor(order, blocked)).toBeTruthy();
    expect(() => forgetOrderKey(blocked)).not.toThrow();
  });
});
