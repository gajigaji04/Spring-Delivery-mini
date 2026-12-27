import type { AdminPayment } from '../api/types';
import { won } from '../components/format';

export const REASON_MAX = 200;

/** 최종 판단은 서버가 하고, 여기서는 잘못 입력한 금액을 보내기 전에 알려 준다 */
export function refundAmountError(input: string, refundable: number): string | null {
  const text = input.trim();
  if (!/^\d+$/.test(text) || Number(text) === 0) return '환불 금액을 1원 이상 숫자로 입력해 주세요.';
  if (Number(text) > refundable) return `환불할 수 있는 금액은 최대 ${won(refundable)}입니다.`;
  return null;
}

/** 환불할 수 없는 이유. 환불할 수 있으면 null */
export function notRefundableReason(payment: Pick<AdminPayment, 'status' | 'orderStatus' | 'refundableAmount'>): string | null {
  if (payment.refundableAmount > 0) return null;
  if (payment.status === 'REFUNDED') return '전액 환불됨';
  if (payment.status === 'CANCELLED') return '주문 취소됨';
  return '배달 완료 후 가능';
}

/**
 * 응답을 받지 못해 같은 환불을 다시 보낼 때는 같은 키를, 내용을 바꾸면 새 키를 쓴다.
 * 성공하면 지워야 같은 금액을 한 번 더 환불할 수 있다
 */
export function createRefundKeys(newKey: () => string = () => crypto.randomUUID()) {
  const keys = new Map<string, string>();
  const idOf = (paymentId: number, amount: number, reason: string) => JSON.stringify([paymentId, amount, reason]);
  return {
    keyFor(paymentId: number, amount: number, reason: string): string {
      const id = idOf(paymentId, amount, reason);
      const key = keys.get(id) ?? newKey();
      keys.set(id, key);
      return key;
    },
    forget(paymentId: number, amount: number, reason: string): void {
      keys.delete(idOf(paymentId, amount, reason));
    },
  };
}
