// @vitest-environment jsdom
import { screen } from '@testing-library/react';
import { describe, expect, it } from 'vitest';
import type { PaymentAttempt, ReconciliationMismatch, ReconciliationRun } from '../../api/types';
import { apiError, renderApp, type FakeRoutes } from '../../test/renderApp';
import AdminReconciliationPage from './AdminReconciliationPage';

const mismatch: ReconciliationMismatch = {
  id: 5, kind: 'SETTLEMENT', type: 'SALES_MISMATCH', status: 'OPEN', referenceKey: '7:2026-12-23', orderId: null,
  storeId: 7, storeName: '치킨집', settlementDate: '2026-12-23', internalAmount: 19000, comparedAmount: 9500,
  detail: '판매 원장 2건 / 정산 1건', firstFoundDate: '2026-12-23', firstFoundAt: '2026-12-24T02:10:00',
  lastCheckedAt: '2026-12-24T02:10:00', resolvedAt: null, handledBy: null, handleNote: null,
};
const attempt: PaymentAttempt = {
  id: 9, orderId: 31, paymentKey: 'pk_9', amount: 36000, status: 'NEEDS_REVIEW', checkCount: 8, lastError: '시간 초과',
  requestedAt: '2026-12-24T10:00:00', handledBy: null, handledAt: null, handleNote: null,
};
const run: ReconciliationRun = {
  id: 1, kind: 'TOSS', targetDate: '2026-12-23', status: 'FAILED', checkedCount: 0, inProgressCount: 0, mismatchCount: 0,
  ignoredCount: 0, internalApprovedAmount: 0, internalCanceledAmount: 0, comparedApprovedAmount: 0, comparedCanceledAmount: 0,
  error: '토스 응답 시간 초과', startedAt: '2026-12-24T02:10:00', finishedAt: '2026-12-24T02:10:02',
};

const open = (tab: string, routes: FakeRoutes) =>
  renderApp(<AdminReconciliationPage />, {
    role: 'ADMIN',
    path: '/admin/reconciliation',
    url: `/admin/reconciliation${tab && `?tab=${tab}`}`,
    routes,
  });

describe('관리자 대사 화면', () => {
  it('불일치는 처리 내용을 적어야 닫히고, 닫으면 목록에서 빠진다', async () => {
    let items = [mismatch];
    const { user, sent } = open('', {
      'GET /api/admin/reconciliations/mismatches': () => ({ body: items }),
      'PATCH /api/admin/reconciliations/mismatches/5/close': () => {
        items = [];
        return { status: 204 };
      },
    });

    await screen.findByText('판매 합계가 다름');
    screen.getByText(/치킨집/);
    screen.getByText(/19,000/);
    await user.click(screen.getByRole('button', { name: '닫기' }));
    await user.click(screen.getByRole('button', { name: '처리 완료' }));
    screen.getByText(/처리 내용을 입력해 주세요/);
    expect(sent).toEqual([]);

    await user.type(screen.getByLabelText('처리 내용'), '9,500원 별도 송금');
    await user.click(screen.getByRole('button', { name: '처리 완료' }));
    await screen.findByText('확인할 불일치가 없습니다.');
    expect(sent).toEqual([
      { route: 'PATCH /api/admin/reconciliations/mismatches/5/close', body: { note: '9,500원 별도 송금' } },
    ]);
  });

  it('확인 필요 결제를 다시 확인하면 요청했다고 알려 준다', async () => {
    let items = [attempt];
    const { user } = open('attempts', {
      'GET /api/admin/payment-attempts': () => ({ body: items }),
      'PATCH /api/admin/payment-attempts/9/recheck': () => {
        items = [];
        return { body: { ...attempt, status: 'UNKNOWN' } };
      },
    });

    await user.click(await screen.findByRole('button', { name: '다시 확인' }));
    await screen.findByText(/주문 #31 결제를 다시 확인합니다/);
    await screen.findByText('확인할 결제가 없습니다.');
  });

  it('실패한 대사는 일치로 보이지 않고 원인을 보여 주며, 실행 오류도 표시한다', async () => {
    const { user, sent } = open('runs', {
      'GET /api/admin/reconciliations': () => ({ body: [run] }),
      'POST /api/admin/reconciliations': () => apiError(409, null, '다른 대사가 진행 중입니다.'),
    });

    await screen.findByText('실패');
    screen.getByText('토스 응답 시간 초과');
    expect(screen.queryByText('일치')).toBeNull();
    await user.click(screen.getByRole('button', { name: '대사 실행' }));
    await screen.findByText(/다른 대사가 진행 중입니다/);
    expect(sent).toHaveLength(1);
  });
});
