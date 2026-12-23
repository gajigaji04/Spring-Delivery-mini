import { describe, expect, it } from 'vitest';
import type { OrderStatus } from '../api/types';
import { isInProgress, nextStep } from './orderFlow';

describe('orderFlow', () => {
  it('결제완료부터 한 단계씩 수락 → 조리 → 배달 → 배달완료로 간다', () => {
    const path: OrderStatus[] = ['PAYMENT_COMPLETED'];
    for (let step = nextStep(path[0]); step; step = nextStep(step.to)) path.push(step.to);
    expect(path).toEqual(['PAYMENT_COMPLETED', 'ORDER_ACCEPTED', 'COOKING', 'DELIVERING', 'DELIVERY_COMPLETED']);
  });

  it('결제 전이거나 취소된 주문은 사장님이 처리할 단계가 없다', () => {
    expect(nextStep('ORDER_REQUEST')).toBeUndefined();
    expect(nextStep('ORDER_CANCELLED')).toBeUndefined();
  });

  it('진행 중은 수락 뒤부터 배달이 끝나기 전까지', () => {
    const all: OrderStatus[] = [
      'ORDER_REQUEST', 'PAYMENT_COMPLETED', 'ORDER_ACCEPTED', 'COOKING', 'DELIVERING', 'DELIVERY_COMPLETED', 'ORDER_CANCELLED',
    ];
    expect(all.filter(isInProgress)).toEqual(['ORDER_ACCEPTED', 'COOKING', 'DELIVERING']);
  });
});
