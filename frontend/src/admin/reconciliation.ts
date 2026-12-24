import type { MismatchType, ReconciliationKind } from '../api/types';

export const KIND_LABEL: Record<ReconciliationKind, string> = { TOSS: '토스 대사', SETTLEMENT: '정산 대사' };

/** 불일치 종류 — 이름과 무엇을 확인해야 하는지 */
export const MISMATCH: Record<MismatchType, { label: string; hint: string }> = {
  PG_ONLY: { label: '토스에만 있는 결제', hint: '고객 돈은 받았는데 내부 결제 기록이 없습니다.' },
  INTERNAL_ONLY: { label: '토스에 없는 결제', hint: '내부 기록은 있는데 토스에 승인된 결제가 없습니다.' },
  AMOUNT_MISMATCH: { label: '승인 금액이 다름', hint: '토스 승인 금액과 내부 결제 금액이 다릅니다.' },
  BALANCE_MISMATCH: { label: '남은 금액이 다름', hint: '취소·환불이 한쪽에만 반영됐습니다.' },
  SETTLEMENT_MISSING: { label: '정산 누락', hint: '판매가 있는데 정산이 없습니다. 재집계하면 해결됩니다.' },
  SALES_MISMATCH: { label: '판매 합계가 다름', hint: '정산에 적힌 판매가 실제 결제 합계와 다릅니다.' },
  REFUND_MISMATCH: { label: '환불 차감이 다름', hint: '정산에 적힌 환불이 차감한 환불 합계와 다릅니다.' },
  CARRYOVER_MISMATCH: { label: '이월 금액이 다름', hint: '이월받은 금액이 앞 정산에서 넘긴 금액과 다릅니다.' },
  REFUND_NOT_DEDUCTED: { label: '차감되지 않은 환불', hint: '다음 날 정산까지 끝났는데 환불이 차감되지 않았습니다.' },
};

/** 서버 HandleNoteRequest와 같은 한도 */
export const NOTE_MAX = 500;

/** 처리 내용 검사 — 통과하면 null, 아니면 화면에 보일 안내 문장 */
export function noteError(note: string): string | null {
  return note.trim() ? null : '처리 내용을 입력해 주세요. 나중에 확인할 근거로 남습니다.';
}
