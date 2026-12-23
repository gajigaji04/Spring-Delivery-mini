import type { RejectReason } from '../api/types';

/** 서버 OrderRejection.DETAIL_MAX와 같은 한도 */
export const REJECT_DETAIL_MAX = 100;

/** 거절 입력 검사 — 통과하면 null, 아니면 화면에 보일 안내 문장 (서버도 같은 규칙을 400으로 막음) */
export function rejectError(reason: RejectReason | undefined, detail: string): string | null {
  if (!reason) return '거절 사유를 골라 주세요.';
  const length = detail.trim().length;
  if (reason.detailRequired && length === 0) return '이 사유는 설명을 함께 적어 주세요. 고객에게 그대로 보입니다.';
  return length > REJECT_DETAIL_MAX ? `설명은 ${REJECT_DETAIL_MAX}자 이하로 적어 주세요.` : null;
}
