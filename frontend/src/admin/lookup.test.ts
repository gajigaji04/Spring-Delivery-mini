import { describe, expect, it } from 'vitest';
import { historyLabel, historyTarget, keywordError, missingActorLabel } from './lookup';

describe('조회 화면', () => {
  it('검색어는 두 글자부터, 주문번호는 한 자리도 된다', () => {
    for (const ok of ['7', '#7', ' 7 ', '치킨', 'ab', 'a'.repeat(50)]) expect(keywordError(ok)).toBeNull();
    for (const bad of ['', ' ', 'a', '#', ' 가 ', 'a'.repeat(51)]) expect(keywordError(bad)).not.toBeNull();
  });

  it('이력을 처리 이름과 대상으로 표시한다', () => {
    expect(historyLabel({ action: 'PENDING' })).toBe('정산 재집계');
    expect(historyTarget({ type: 'REFUND', targetId: 12, subject: '데모 치킨' })).toBe('주문 #12 · 데모 치킨');
    expect(historyLabel({ action: 'FEE_RATE_CHANGED' })).toBe('수수료율 변경');
    expect(historyTarget({ type: 'FEE_RATE', targetId: 3, subject: '데모 치킨' })).toBe('매장 #3 · 데모 치킨');
  });

  it('처리자가 없으면 이유를 표시한다', () => {
    expect(missingActorLabel({ type: 'REFUND' })).toBe('기록 없음·비공개');
    expect(missingActorLabel({ type: 'FEE_RATE' })).toBe('비공개');
  });
});
