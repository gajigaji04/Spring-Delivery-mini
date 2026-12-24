import { ApiError } from '../api/client';
import type { Menu } from '../api/types';

export interface CartCheck {
  /** 삭제됐거나 다른 매장의 메뉴로 바뀐 것 */
  staleIds: number[];
  /** 서버 최신 메뉴 정보 (이름·가격 표시 갱신용) */
  current: Map<number, Menu>;
}

/**
 * 장바구니는 브라우저에 있어 메뉴가 삭제돼도 모른다. 주문하면 서버가 404로 막지만 어떤 메뉴인지 알 수 없어 먼저 확인한다.
 * 404만 판매 종료로 보고, 네트워크 오류면 막지 않는다
 */
export async function checkCartMenus(
  lines: { menu: Pick<Menu, 'id' | 'storeId'> }[],
  fetchMenu: (id: number) => Promise<Menu>,
): Promise<CartCheck> {
  const staleIds: number[] = [];
  const current = new Map<number, Menu>();
  await Promise.all(
    lines.map(async ({ menu }) => {
      try {
        const latest = await fetchMenu(menu.id);
        // 같은 id가 다른 매장 메뉴로 쓰이는 경우(초기화 뒤 id 재사용)도 담은 메뉴가 아님
        if (latest.storeId !== menu.storeId) staleIds.push(menu.id);
        else current.set(menu.id, latest);
      } catch (err) {
        if (err instanceof ApiError && err.status === 404) staleIds.push(menu.id);
      }
    }),
  );
  // 화면 표시 순서가 응답 도착 순서에 흔들리지 않도록 장바구니 순서로
  const order = new Map(lines.map((l, i) => [l.menu.id, i]));
  staleIds.sort((a, b) => (order.get(a) ?? 0) - (order.get(b) ?? 0));
  return { staleIds, current };
}
