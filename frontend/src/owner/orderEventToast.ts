import type { OwnerOrderEvent } from '../api/types';
import { won } from '../components/format';

/**
 * 실시간 주문 알림을 받은 사장님에게 보일 토스트 문구
 * 환불은 관리자가 배달 완료 뒤에 하는 일이라 고객 취소와 구분해 적는다
 */
export function orderEventToast(e: OwnerOrderEvent, storeName?: string): string {
  const order = `#${e.orderId}${storeName ? ` · ${storeName}` : ''}`;
  switch (e.type) {
    case 'PAYMENT_COMPLETED':
      return `새 주문 ${order} · ${won(e.amount)}`;
    case 'ORDER_CANCELLED':
      return `고객이 주문을 취소했어요 ${order} · ${won(e.amount)}`;
    case 'PAYMENT_REFUNDED':
      return `주문 ${order} · ${won(e.amount)} 환불`;
    default:
      // 서버가 먼저 배포돼 모르는 종류가 와도 서버 문구는 보여 줌
      return e.message;
  }
}
