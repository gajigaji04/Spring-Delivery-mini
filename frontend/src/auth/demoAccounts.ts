import { authApi } from '../api/endpoints';
import type { Role } from '../api/types';

/** 관리자는 password가 null */
export interface DemoAccount {
  role: Role;
  username: string;
  password: string | null;
}

export const DEMO_LABEL: Record<Role, { title: string; hint: string }> = {
  CUSTOMER: { title: '고객 체험하기', hint: '메뉴 담기 · 주문 · 결제' },
  OWNER: { title: '사장님 체험하기', hint: '주문 수락 · 매출 · 정산' },
  ADMIN: { title: '관리자 체험하기', hint: '정산 확정·지급 · 사장님 승인' },
};

const ORDER: Role[] = ['CUSTOMER', 'OWNER', 'ADMIN'];

/** 고객, 사장님, 관리자 순. 모르는 역할이나 비밀번호가 없는 고객, 사장님은 버린다 */
export function orderDemoAccounts(list: DemoAccount[]): DemoAccount[] {
  return list
    .filter((a) => ORDER.includes(a.role) && (a.role === 'ADMIN' || !!a.password))
    .sort((a, b) => ORDER.indexOf(a.role) - ORDER.indexOf(b.role));
}

/** 로그인 화면과 상단 DEMO 표시가 함께 쓰므로 한 번만 요청한다. 실패하면 다음에 다시 시도한다 */
let cached: Promise<DemoAccount[]> | null = null;
export function loadDemoAccounts(): Promise<DemoAccount[]> {
  if (!cached) {
    cached = authApi
      .demoAccounts()
      .then(orderDemoAccounts)
      .catch(() => {
        cached = null;
        return [];
      });
  }
  return cached;
}
