import { describe, expect, it } from 'vitest';
import { orderLabel, rejectionText } from '../components/format';
import { rejectError } from './rejectOrder';

const soldOut = { code: 'SOLD_OUT', name: '재료 소진', detailRequired: false };
const etc = { code: 'ETC', name: '기타', detailRequired: true };

describe('주문 거절', () => {
  it('사유를 골라야 하고, 기타는 설명이 필요하다', () => {
    expect(rejectError(undefined, '설명')).not.toBeNull();
    expect(rejectError(soldOut, '')).toBeNull();
    expect(rejectError(etc, '  ')).not.toBeNull();
    expect(rejectError(etc, '기계 고장')).toBeNull();
    expect(rejectError(soldOut, '가'.repeat(100))).toBeNull();
    expect(rejectError(soldOut, '가'.repeat(101))).not.toBeNull();
  });

  it('매장이 거절한 주문은 고객 취소와 다르게 표시한다', () => {
    const rejection = { code: 'SOLD_OUT', reason: '재료 소진', detail: null, rejectedAt: '2026-12-23T18:00:00' };
    expect(orderLabel({ status: 'ORDER_CANCELLED', rejection })).toBe('매장 거절');
    expect(orderLabel({ status: 'ORDER_CANCELLED', rejection: null })).toBe('취소');
    expect(rejectionText(rejection)).toBe('재료 소진');
    expect(rejectionText({ ...rejection, detail: '닭이 떨어졌어요' })).toBe('재료 소진 · 닭이 떨어졌어요');
  });
});
