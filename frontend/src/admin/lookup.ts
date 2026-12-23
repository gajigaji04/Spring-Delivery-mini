import type { HistoryItem, HistoryType, Role } from '../api/types';

export const SEARCH_MAX = 50;

/** 서버 SearchService와 같은 규칙 — 통과하면 null, 아니면 화면에 보일 안내 문장 */
export function keywordError(input: string): string | null {
  const keyword = input.trim();
  if (/^#?\d{1,18}$/.test(keyword)) return null; // 주문번호는 한 자리도 있음
  if (keyword.length < 2) return '두 글자 이상 입력해 주세요. 주문번호는 한 자리도 됩니다.';
  return keyword.length > SEARCH_MAX ? `검색어는 ${SEARCH_MAX}자 이하로 입력해 주세요.` : null;
}

export const ROLE_LABEL: Record<Role, string> = { CUSTOMER: '고객', OWNER: '사장님', ADMIN: '관리자' };

export const HISTORY_TYPES: [HistoryType | '', string][] = [
  ['', '전체'],
  ['SETTLEMENT', '정산'],
  ['OWNER_APPLICATION', '사장님 신청'],
  ['REFUND', '환불'],
  ['FEE_RATE', '수수료율'],
];

const ACTION_LABEL: Record<HistoryItem['action'], string> = {
  PENDING: '정산 재집계',
  CONFIRMED: '정산 확정',
  PAID: '정산 지급',
  APPROVED: '사장님 신청 승인',
  REJECTED: '사장님 신청 거절',
  REFUNDED: '환불',
  FEE_RATE_CHANGED: '수수료율 변경',
};

export function historyLabel(item: Pick<HistoryItem, 'action'>): string {
  return ACTION_LABEL[item.action];
}

const TARGET_LABEL: Record<HistoryType, string> = { SETTLEMENT: '정산', OWNER_APPLICATION: '신청', REFUND: '주문', FEE_RATE: '매장' };

/** 처리자가 없을 때 — 환불은 V29 이전 기록이 없거나 체험 관리자에게 가려진 것이고, 응답만으로는 구분할 수 없음 */
export function missingActorLabel(item: Pick<HistoryItem, 'type'>): string {
  return item.type === 'REFUND' ? '기록 없음·비공개' : '비공개';
}

/** 주문 #12 · 데모 치킨 */
export function historyTarget(item: Pick<HistoryItem, 'type' | 'targetId' | 'subject'>): string {
  return `${TARGET_LABEL[item.type]} #${item.targetId} · ${item.subject}`;
}
