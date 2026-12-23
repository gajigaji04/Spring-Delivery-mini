import type { OrderStatus } from '../api/types';

/** 사장님이 `PATCH /api/orders/{id}/status`로 바꿀 수 있는 상태 */
export type OwnerTransition = 'ORDER_ACCEPTED' | 'COOKING' | 'DELIVERING' | 'DELIVERY_COMPLETED';

export interface NextStep {
  to: OwnerTransition;
  /** 버튼 문구 */
  action: string;
  /** 처리한 뒤 토스트 문구 */
  done: string;
}

// 서버 Order의 전이 규칙과 같은 순서 — 홈·주문 관리·주문 상세가 함께 써서 화면마다 다음 단계가 어긋나지 않게 함
const NEXT: Partial<Record<OrderStatus, NextStep>> = {
  PAYMENT_COMPLETED: { to: 'ORDER_ACCEPTED', action: '주문 수락', done: '주문을 수락했어요' },
  ORDER_ACCEPTED: { to: 'COOKING', action: '조리 시작', done: '조리를 시작했어요' },
  COOKING: { to: 'DELIVERING', action: '배달 출발', done: '배달을 출발했어요' },
  DELIVERING: { to: 'DELIVERY_COMPLETED', action: '배달 완료', done: '배달 완료로 처리했어요' },
};

/** 사장님이 할 다음 처리 — 결제 전이거나 끝난 주문이면 undefined */
export function nextStep(status: OrderStatus): NextStep | undefined {
  return NEXT[status];
}

/** 수락한 뒤 배달이 끝나기 전 (조리 대기·조리 중·배달 중) */
export function isInProgress(status: OrderStatus): boolean {
  return status === 'ORDER_ACCEPTED' || status === 'COOKING' || status === 'DELIVERING';
}
