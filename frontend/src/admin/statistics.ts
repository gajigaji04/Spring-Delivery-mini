import type { DailySales, OrderStatus, OrderStatusCount } from '../api/types';
import { addDays } from '../owner/derive';

/** 서버 한도(StatisticsService.MAX_DAYS)가 90일 */
export const STAT_PERIODS = [7, 30, 90] as const;

/** 오늘을 포함한 최근 n일 (양 끝 포함) */
export function periodRange(today: string, days: number): { from: string; to: string } {
  return { from: addDays(today, 1 - days), to: today };
}

/** 세로축 최댓값 — 1·2·5 × 10ⁿ 중 최댓값 이상인 가장 작은 수 (눈금이 읽기 쉬운 숫자가 되도록) */
export function niceMax(value: number): number {
  if (value <= 0) return 1;
  const unit = 10 ** Math.floor(Math.log10(value));
  return [1, 2, 5, 10].map((m) => m * unit).find((v) => v >= value) ?? 10 * unit;
}

/** 축 눈금용 짧은 금액: 1,500,000 → 150만 */
export function shortWon(value: number): string {
  if (value >= 100_000_000) return `${(value / 100_000_000).toLocaleString('ko-KR')}억`;
  if (value >= 10_000) return `${(value / 10_000).toLocaleString('ko-KR')}만`;
  return value.toLocaleString('ko-KR');
}

/** 매출이 가장 큰 날 — 모두 0이면 null, 같으면 최근 날 */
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

/** 서버는 있는 상태만 돌려줌 → 주문 흐름 순서로 일곱 상태를 모두 채우고 비율(%)을 붙임 */
export function statusRows(counts: OrderStatusCount[]): { status: OrderStatus; count: number; percent: number }[] {
  const total = counts.reduce((s, c) => s + c.count, 0);
  return STATUS_FLOW.map((status) => {
    const count = counts.find((c) => c.status === status)?.count ?? 0;
    return { status, count, percent: total ? Math.round((count / total) * 1000) / 10 : 0 };
  });
}
