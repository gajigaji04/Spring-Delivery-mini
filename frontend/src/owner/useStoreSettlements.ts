import { settlementApi } from '../api/endpoints';
import type { Settlement } from '../api/types';
import { useAsync } from '../hooks/useAsync';
import { addDays, byDateDesc, seoulDate } from './derive';

const PAGE_SIZE = 100;

/** 오늘 정산은 다음 날 01:00 이후에 집계되므로 어제까지 조회한다. 행이 늘 수 있어 다음 페이지가 없을 때까지 받는다 */
export function useStoreSettlements(storeId: number | null, days: number) {
  const today = seoulDate(new Date());
  const to = addDays(today, -1);
  const from = addDays(today, -days);
  const state = useAsync(async () => {
    if (storeId === null) return [] as Settlement[];
    const rows: Settlement[] = [];
    for (let page = 0; ; page++) {
      const r = await settlementApi.mine({ storeId, from, to, page, size: PAGE_SIZE });
      rows.push(...r.items);
      if (!r.hasNext) break;
    }
    return byDateDesc(rows);
  }, [storeId, from, to]);
  return { ...state, from, to };
}
