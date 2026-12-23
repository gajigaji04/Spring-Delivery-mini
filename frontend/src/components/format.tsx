import type { Order, OrderRejection, OrderStatus, PaymentStatus, SettlementStatus } from '../api/types';

/** 금액은 서버와 같이 정수(원). 디자인 표기는 ₩ 접두 + 자릿수 고정 숫자(tabular-nums) */
export function won(value: number): string {
  return `₩${Math.round(value).toLocaleString('ko-KR')}`;
}

export function Money({ value }: { value: number }) {
  return <span className="num">{won(value)}</span>;
}

/** 서버 시각은 Asia/Seoul 기준 오프셋 없는 문자열 → Date로 바꾸면 브라우저 시간대가 섞이므로 문자열 그대로 자름 */
export function formatDateTime(value: string | null | undefined): string {
  if (!value) return '-';
  return value.replace('T', ' ').slice(0, 16);
}

export const orderStatusLabel: Record<OrderStatus, string> = {
  ORDER_REQUEST: '결제 대기',
  PAYMENT_COMPLETED: '결제 완료',
  ORDER_ACCEPTED: '주문 수락',
  COOKING: '조리 중',
  DELIVERING: '배달 중',
  DELIVERY_COMPLETED: '배달 완료',
  ORDER_CANCELLED: '취소',
};

/** 사장님 관점 — 결제 완료 = 수락 대기, 수락 = 조리 대기 (다음에 할 일이 보이도록) */
export const ownerStatusLabel: Record<OrderStatus, string> = {
  ...orderStatusLabel,
  PAYMENT_COMPLETED: '수락 대기',
  ORDER_ACCEPTED: '조리 대기',
};

/** 매장이 거절한 주문은 고객이 취소한 주문과 상태(ORDER_CANCELLED)가 같아 거절 기록으로 구분 */
export function orderLabel(order: Pick<Order, 'status' | 'rejection'>): string {
  return order.rejection ? '매장 거절' : orderStatusLabel[order.status];
}

export function rejectionText(rejection: OrderRejection): string {
  return rejection.detail ? `${rejection.reason} · ${rejection.detail}` : rejection.reason;
}

/** 상태 의미 색 — 대기(행동 필요)·진행·완료·예정·취소 (디자인 03 상태 의미) */
export const orderStatusTone: Record<OrderStatus, Tone> = {
  ORDER_REQUEST: 'warn',
  PAYMENT_COMPLETED: 'wait',
  ORDER_ACCEPTED: 'prog',
  COOKING: 'prog',
  DELIVERING: 'prog',
  DELIVERY_COMPLETED: 'ok',
  ORDER_CANCELLED: 'neutral',
};

export const paymentStatusLabel: Record<PaymentStatus, string> = {
  COMPLETED: '결제 완료',
  CANCELLED: '결제 취소',
  PARTIALLY_REFUNDED: '부분 환불',
  REFUNDED: '환불',
};

export const settlementStatusLabel: Record<SettlementStatus, string> = {
  PENDING: '정산 예정',
  CONFIRMED: '입금 대기',
  PAID: '지급 완료',
};

export type Tone = 'neutral' | 'ok' | 'warn' | 'danger' | 'prog' | 'wait';

export function StatusBadge({ label, tone = 'neutral' }: { label: string; tone?: Tone }) {
  return <span className={`badge badge--${tone}`}>{label}</span>;
}
