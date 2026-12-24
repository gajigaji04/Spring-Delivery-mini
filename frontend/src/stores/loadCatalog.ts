import { menuApi, storeApi } from '../api/endpoints';
import type { PageResult } from '../api/client';
import type { Store } from '../api/types';
import { summarizeMenus, type MenuSummary } from './storeCatalog';

/**
 * 서버에 검색과 정렬이 없어 매장과 메뉴를 끝까지 받는다.
 * 요청이 끝없이 늘지 않도록 상한을 두고, 넘으면 complete를 false로 줘 화면에서 안내한다
 */
const PAGE_SIZE = 100; // 서버 최대 (PageQuery.MAX_SIZE)
export const MAX_PAGES = 10; // 매장·메뉴 각각 최대 1,000건

async function loadAll<T>(fetchPage: (page: number) => Promise<PageResult<T>>): Promise<{ items: T[]; complete: boolean }> {
  const items: T[] = [];
  for (let page = 0; page < MAX_PAGES; page++) {
    const r = await fetchPage(page);
    items.push(...r.items);
    if (!r.hasNext) return { items, complete: true };
  }
  return { items, complete: false };
}

export interface CatalogData {
  stores: Store[];
  /** 매장이 상한보다 많아 일부만 받았는지 */
  storesComplete: boolean;
  /** 일부 메뉴로 만든 요약은 틀린 수치라, 끝까지 받지 못했으면 null */
  menus: Map<number, MenuSummary> | null;
}

export async function loadCatalogData(): Promise<CatalogData> {
  const [stores, menus] = await Promise.allSettled([
    loadAll((page) => storeApi.list(page, PAGE_SIZE)),
    loadAll((page) => menuApi.list(page, PAGE_SIZE)),
  ]);
  if (stores.status === 'rejected') throw stores.reason; // 매장을 못 받으면 화면 전체 오류(재시도)
  return {
    stores: stores.value.items,
    storesComplete: stores.value.complete,
    // 메뉴를 받지 못해도 매장 목록은 보여 준다
    menus: menus.status === 'fulfilled' && menus.value.complete ? summarizeMenus(menus.value.items) : null,
  };
}
