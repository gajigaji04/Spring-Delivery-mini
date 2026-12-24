import type { DemoAccount } from '../auth/demoAccounts';

/** 서버 OwnerApplicationRejectRequest와 같은 한도 (255자, 앞뒤 공백 제외) */
export const REJECT_REASON_MAX = 255;

/** 통과하면 null. 서버도 막지만 눌렀는데 아무 반응이 없어 보이지 않도록 먼저 이유를 보여 준다 */
export function rejectReasonError(reason: string): string | null {
  const trimmed = reason.trim();
  if (!trimmed) return '거절 사유를 입력해 주세요. 신청자에게 그대로 보입니다.';
  if (trimmed.length > REJECT_REASON_MAX) return `거절 사유는 ${REJECT_REASON_MAX}자 이하로 입력해 주세요.`;
  return null;
}

/** 체험 관리자에게는 데모 회원의 신청만 보인다. 그 이유를 안내할지 정하는 데 쓴다 */
export function isDemoAdmin(username: string | undefined, demoAccounts: DemoAccount[] | null | undefined): boolean {
  if (!username || !demoAccounts) return false;
  return demoAccounts.some((a) => a.role === 'ADMIN' && a.username === username);
}
