import type { OrderStatus } from '../api/types';
import { isInProgress } from './orderFlow';

/**
 * 사장님이 처리한 결과를 고객 화면에 새로고침 없이 보여 준다.
 * 고객까지 SSE로 연결하면 무료 배포의 연결 수가 늘어나므로, 상태가 바뀔 수 있는 주문을 보고 있을 때만 다시 조회한다
 */
export const ORDER_POLL_MS = 10_000;

/** 결제 완료부터 배달 중까지는 사장님이 상태를 바꿀 수 있다 */
export function isAwaitingStoreUpdate(status: OrderStatus): boolean {
  return status === 'PAYMENT_COMPLETED' || isInProgress(status);
}

/** 규칙은 서버의 Order.cancel과 같아야 한다 */
export function isCancellable(status: OrderStatus): boolean {
  return status === 'ORDER_REQUEST' || status === 'PAYMENT_COMPLETED';
}
