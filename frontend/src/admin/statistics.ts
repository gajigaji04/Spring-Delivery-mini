import type { DailySales, OrderStatus, OrderStatusCount } from '../api/types';
import { addDays } from '../owner/derive';

/** 서버 한도(StatisticsService.MAX_DAYS)가 90일 */
export const STAT_PERIODS = [7, 30, 90] as const;

/** 오늘을 포함한 최근 n일 */
export function periodRange(today: string, days: number): { from: string; to: string } {
  return { from: addDays(today, 1 - days), to: today };
}

/** 눈금이 읽기 쉽도록 1, 2, 5에 10의 거듭제곱을 곱한 수 중에서 고른다 */
export function niceMax(value: number): number {
  if (value <= 0) return 1;
  const unit = 10 ** Math.floor(Math.log10(value));
  return [1, 2, 5, 10].map((m) => m * unit).find((v) => v >= value) ?? 10 * unit;
}

/** 예: 1500000이면 150만 */
export function shortWon(value: number): string {
  if (value >= 100_000_000) return `${(value / 100_000_000).toLocaleString('ko-KR')}억`;
  if (value >= 10_000) return `${(value / 10_000).toLocaleString('ko-KR')}만`;
  return value.toLocaleString('ko-KR');
}

/** 모두 0이면 null, 같으면 최근 날 */
export function bestDay(daily: DailySales[]): DailySales | null {
  return daily.reduce<DailySales | null>(
    (best, d) => (d.salesAmount > 0 && d.salesAmount >= (best?.salesAmount ?? 0) ? d : best),
    null,
  );
}

const STATUS_FLOW: OrderStatus[] = [
  'ORDER_REQUEST',
  'PAYMENT_COMPLETED',
  'ORDER_ACCEPTED',
  'COOKING',
  'DELIVERING',
  'DELIVERY_COMPLETED',
  'ORDER_CANCELLED',
];

/** 서버는 주문이 있는 상태만 주므로 없는 상태는 0으로 채운다 */
export function statusRows(counts: OrderStatusCount[]): { status: OrderStatus; count: number; percent: number }[] {
  const total = counts.reduce((s, c) => s + c.count, 0);
  return STATUS_FLOW.map((status) => {
    const count = counts.find((c) => c.status === status)?.count ?? 0;
    return { status, count, percent: total ? Math.round((count / total) * 1000) / 10 : 0 };
  });
}
