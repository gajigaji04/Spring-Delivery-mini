// @vitest-environment jsdom
import { screen, waitFor, within } from '@testing-library/react';
import { describe, expect, it, vi } from 'vitest';
import type { AdminPayment } from '../../api/types';
import { apiError, renderApp, type FakeRoutes } from '../../test/renderApp';
import AdminPaymentsPage from './AdminPaymentsPage';

const payment = (overrides: Partial<AdminPayment> = {}): AdminPayment => ({
  id: 519, orderId: 530, storeId: 4, storeName: '치킨집', orderStatus: 'DELIVERY_COMPLETED', status: 'COMPLETED',
  amount: 5000, refundedAmount: 0, refundableAmount: 5000, gatewayPayment: false, paidAt: '2026-12-27T15:00:00',
  ...overrides,
});

const open = (routes: FakeRoutes) => renderApp(<AdminPaymentsPage />, { role: 'ADMIN', path: '/admin/payments', routes });

/** 화면 도구의 sent에는 헤더가 없어 fetch 호출에서 직접 읽는다 */
function recordRefundKeys(): string[] {
  const keys: string[] = [];
  const original = globalThis.fetch;
  vi.stubGlobal('fetch', (input: RequestInfo | URL, init: RequestInit = {}) => {
    const key = (init.headers as Record<string, string> | undefined)?.['Idempotency-Key'];
    if (key) keys.push(key);
    return original(input, init);
  });
  return keys;
}

describe('관리자 결제 화면', () => {
  it('부분 환불하면 금액과 사유를 보내고 목록의 남은 금액이 바뀐다', async () => {
    let item = payment();
    const { user, sent } = open({
      'GET /api/admin/payments': () => ({ body: [item] }),
      'POST /api/admin/payments/519/refunds': () => {
        item = payment({ status: 'PARTIALLY_REFUNDED', refundedAmount: 2000, refundableAmount: 3000 });
        return { status: 201, body: { amount: 2000 } };
      },
    });

    await user.click(await screen.findByRole('button', { name: '결제 #519 환불' }));
    await user.type(screen.getByLabelText(/환불 금액/), '5001');
    await user.click(screen.getByRole('button', { name: '환불하기' }));
    screen.getByText(/최대 ₩5,000입니다/);
    expect(sent).toEqual([]);

    await user.clear(screen.getByLabelText(/환불 금액/));
    await user.type(screen.getByLabelText(/환불 금액/), '2000');
    await user.type(screen.getByLabelText(/사유/), '음료 누락');
    await user.click(screen.getByRole('button', { name: /₩2,000 환불하기/ }));

    await screen.findByText(/₩2,000 환불했습니다/);
    expect(sent).toEqual([
      { route: 'POST /api/admin/payments/519/refunds', body: { amount: 2000, reason: '음료 누락' } },
    ]);
    const table = screen.getByRole('table');
    await within(table).findByText('부분 환불');
    within(table).getByText(/3,000/);
    expect(screen.queryByLabelText(/환불 금액/)).toBeNull();
  });

  it('실패한 뒤 같은 내용으로 다시 누르면 같은 키를 보낸다', async () => {
    let tries = 0;
    const { user } = open({
      'GET /api/admin/payments': () => ({ body: [payment()] }),
      'POST /api/admin/payments/519/refunds': () =>
        ++tries === 1 ? apiError(500, null) : { status: 201, body: { amount: 1000 } },
    });
    const keys = recordRefundKeys();

    await user.click(await screen.findByRole('button', { name: '결제 #519 환불' }));
    await user.type(screen.getByLabelText(/환불 금액/), '1000');
    await user.click(screen.getByRole('button', { name: /₩1,000 환불하기/ }));
    await screen.findByRole('alert');
    await user.click(await screen.findByRole('button', { name: /₩1,000 환불하기/ }));

    await screen.findByText(/₩1,000 환불했습니다/);
    expect(keys).toHaveLength(2);
    expect(keys[0]).toBe(keys[1]);
  });

  it('전액 환불은 남은 금액을 확인한 뒤에만 보낸다', async () => {
    let item = payment({ status: 'PARTIALLY_REFUNDED', refundedAmount: 2000, refundableAmount: 3000 });
    const { user, sent } = open({
      'GET /api/admin/payments': () => ({ body: [item] }),
      'PATCH /api/admin/payments/519/refund': () => {
        item = payment({ status: 'REFUNDED', refundedAmount: 5000, refundableAmount: 0 });
        return { body: { id: 519, amount: 5000 } };
      },
    });

    await user.click(await screen.findByRole('button', { name: '결제 #519 환불' }));
    await user.click(screen.getByRole('button', { name: '전액 환불' }));
    screen.getByText(/남은 금액 전부/);
    expect(sent).toEqual([]);
    await user.click(screen.getByRole('button', { name: /₩3,000 전액 환불하기/ }));

    await screen.findByText(/₩3,000 환불했습니다/);
    await screen.findByText('전액 환불됨');
    expect(sent).toEqual([{ route: 'PATCH /api/admin/payments/519/refund', body: undefined }]);
  });

  it('다른 관리자가 먼저 환불했으면 이유를 보여 주고 목록을 새로 읽는다', async () => {
    let item = payment();
    const { user } = open({
      'GET /api/admin/payments': () => ({ body: [item] }),
      'PATCH /api/admin/payments/519/refund': () => {
        item = payment({ status: 'REFUNDED', refundedAmount: 5000, refundableAmount: 0 });
        return apiError(409, 'PAYMENT_ALREADY_REFUNDED');
      },
    });

    await user.click(await screen.findByRole('button', { name: '결제 #519 환불' }));
    await user.click(screen.getByRole('button', { name: '전액 환불' }));
    await user.click(screen.getByRole('button', { name: /전액 환불하기/ }));

    await screen.findByText('전액 환불됨');
    screen.getByText('이미 환불된 결제입니다.');
  });

  it('배달 전 결제에는 환불 버튼이 없고, 상태를 고르면 그 상태만 조회한다', async () => {
    const asked: (string | null)[] = [];
    const { user } = open({
      'GET /api/admin/payments': ({ query }) => {
        asked.push(query.get('status'));
        return { body: query.get('status') ? [] : [payment({ orderStatus: 'COOKING', refundableAmount: 0 })] };
      },
    });

    await screen.findByText('배달 완료 후 가능');
    expect(screen.queryByRole('button', { name: /환불/ })).toBeNull();
    await user.selectOptions(screen.getByLabelText('결제 상태'), 'REFUNDED');
    await screen.findByText('조건에 맞는 결제가 없습니다.');
    await waitFor(() => expect(asked).toEqual([null, 'REFUNDED']));
  });
});
