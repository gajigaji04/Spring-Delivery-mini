import { describe, expect, it } from 'vitest';
import { bestDay, niceMax, periodRange, shortWon, statusRows } from './statistics';

const day = (date: string, salesAmount: number) => ({
  date, salesAmount, paymentCount: 1, refundAmount: 0, feeAmount: 0,
});

describe('통계 화면 계산', () => {
  it('기간은 오늘을 포함하고 월·연도를 넘어간다', () => {
    expect(periodRange('2026-01-03', 7)).toEqual({ from: '2025-12-28', to: '2026-01-03' });
    expect(periodRange('2026-01-03', 1)).toEqual({ from: '2026-01-03', to: '2026-01-03' });
  });

  it('세로축 최댓값은 매출 이상인 1·2·5 단위', () => {
    expect([0, 1, 90, 100, 101, 230_000, 510_000].map(niceMax)).toEqual([1, 1, 100, 100, 200, 500_000, 1_000_000]);
  });

  it('축 금액을 만·억으로 줄인다', () => {
    expect([0, 5_000, 25_000, 1_500_000, 200_000_000].map(shortWon)).toEqual(['0', '5,000', '2.5만', '150만', '2억']);
  });

  it('매출이 없으면 최고 매출일이 없고, 같으면 최근 날', () => {
    expect(bestDay([day('2026-01-01', 0)])).toBeNull();
    expect(bestDay([day('2026-01-01', 5), day('2026-01-02', 5), day('2026-01-03', 1)])?.date).toBe('2026-01-02');
  });

  it('없는 상태도 0건으로 채우고 주문 흐름 순서로 보여 준다', () => {
    const rows = statusRows([
      { status: 'ORDER_CANCELLED', count: 1 },
      { status: 'DELIVERY_COMPLETED', count: 2 },
    ]);
    expect(rows.map((r) => r.count)).toEqual([0, 0, 0, 0, 0, 2, 1]);
    expect(rows[5].percent).toBe(66.7);
    expect(statusRows([]).every((r) => r.percent === 0)).toBe(true);
  });
});
