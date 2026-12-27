import { describe, expect, it } from 'vitest';
import { createRefundKeys, notRefundableReason, refundAmountError } from './refund';

describe('환불 입력 확인', () => {
  it('숫자가 아니거나 0이거나 남은 금액을 넘으면 알려 준다', () => {
    for (const bad of ['', '0', '-1', '1.5', '천원']) expect(refundAmountError(bad, 6000)).toMatch(/1원 이상/);
    expect(refundAmountError('6001', 6000)).toMatch(/최대 ₩6,000/);
    expect(refundAmountError(' 6000 ', 6000)).toBeNull();
  });

  it('환불할 수 없는 이유는 상태에 따라 다르다', () => {
    const reason = (status: 'REFUNDED' | 'CANCELLED' | 'COMPLETED', refundableAmount = 0) =>
      notRefundableReason({ status, orderStatus: 'COOKING', refundableAmount });
    expect([reason('REFUNDED'), reason('CANCELLED'), reason('COMPLETED'), reason('COMPLETED', 1)]).toEqual([
      '전액 환불됨', '주문 취소됨', '배달 완료 후 가능', null,
    ]);
  });
});

describe('환불 키', () => {
  it('같은 환불을 다시 보내면 같은 키, 내용이 바뀌거나 성공한 뒤에는 새 키', () => {
    let n = 0;
    const keys = createRefundKeys(() => `k${++n}`);
    expect(keys.keyFor(1, 3000, '누락')).toBe('k1');
    expect(keys.keyFor(1, 3000, '누락')).toBe('k1');
    expect(keys.keyFor(1, 2000, '누락')).toBe('k2');
    expect(keys.keyFor(2, 3000, '누락')).toBe('k3');
    keys.forget(1, 3000, '누락');
    expect(keys.keyFor(1, 3000, '누락')).toBe('k4');
  });
});
