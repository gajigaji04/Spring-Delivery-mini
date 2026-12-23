import { describe, expect, it } from 'vitest';
import type { OwnerOrderEvent } from '../api/types';
import { orderEventToast } from './orderEventToast';

const event = (type: string): OwnerOrderEvent => ({
  notificationId: 1,
  type: type as OwnerOrderEvent['type'],
  orderId: 3,
  storeId: 7,
  amount: 18000,
  message: '서버 문구',
  occurredAt: '2026-12-23T12:00:00',
});

describe('실시간 주문 알림 문구', () => {
  it('새 주문·고객 취소·관리자 환불을 구분해 알린다', () => {
    expect(orderEventToast(event('PAYMENT_COMPLETED'), '치킨집')).toBe('새 주문 #3 · 치킨집 · ₩18,000');
    expect(orderEventToast(event('ORDER_CANCELLED'), '치킨집')).toBe('고객이 주문을 취소했어요 #3 · 치킨집 · ₩18,000');
    expect(orderEventToast(event('PAYMENT_REFUNDED'))).toBe('주문 #3 · ₩18,000 환불');
  });

  it('모르는 종류가 와도 서버 문구를 보여 준다', () => {
    expect(orderEventToast(event('SOMETHING_NEW'))).toBe('서버 문구');
  });
});
