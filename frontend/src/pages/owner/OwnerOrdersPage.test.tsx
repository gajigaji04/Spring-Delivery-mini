// @vitest-environment jsdom
import { screen, waitFor, within } from '@testing-library/react';
import { describe, expect, it } from 'vitest';
import type { Order, OrderStatus } from '../../api/types';
import { apiError, makeOrder, renderApp, type FakeRoutes } from '../../test/renderApp';
import OwnerOrdersPage from './OwnerOrdersPage';

// 서버처럼 주문을 기억하는 가짜 매장 7
function open(orders: Order[], routes: FakeRoutes = {}) {
  const view = renderApp(<OwnerOrdersPage />, {
    role: 'OWNER',
    storeIds: [7],
    routes: {
      'GET /api/stores/7': () => ({
        body: { id: 7, name: '치킨집', description: null, ownerId: 1, createdAt: '2026-12-01T10:00:00', updatedAt: '2026-12-01T10:00:00' },
      }),
      'GET /api/stores/7/orders': () => ({ body: orders }),
      ...routes,
    },
  });
  return view;
}

// 표(넓은 화면)와 카드(휴대폰)가 함께 그려지고 CSS로 하나만 보임 → 표의 행을 기준으로 검사
async function row(id: number) {
  const link = await screen.findByRole('link', { name: `#${id}` });
  return within(link.closest<HTMLElement>('.orow')!);
}

describe('사장님 주문 관리 화면', () => {
  it('버튼을 누를 때마다 수락 → 조리 → 배달 → 배달 완료로 한 단계씩 넘어간다', async () => {
    const order = makeOrder();
    const { user, sent } = open([order], {
      'PATCH /api/orders/3/status': ({ body }) => {
        order.status = (body as { status: OrderStatus }).status;
        return { status: 204 };
      },
    });

    for (const [chip, action] of [
      ['수락 대기', '주문 수락'],
      ['조리 대기', '조리 시작'],
      ['조리 중', '배달 출발'],
      ['배달 중', '배달 완료'],
    ]) {
      const r = await row(3);
      await r.findByText(chip, { selector: '.chip' });
      await user.click(await r.findByRole('button', { name: action }));
    }

    const done = await row(3);
    await done.findByText('배달 완료', { selector: '.chip' });
    expect(done.queryByRole('button')).toBeNull();
    expect(sent.map((s) => s.body)).toEqual([
      { status: 'ORDER_ACCEPTED' },
      { status: 'COOKING' },
      { status: 'DELIVERING' },
      { status: 'DELIVERY_COMPLETED' },
    ]);
  });

  it('다른 기기에서 먼저 처리해 409면 안내하고 최신 상태로 바꾼다', async () => {
    const order = makeOrder({ status: 'COOKING' });
    const { user } = open([order], {
      'PATCH /api/orders/3/status': () => {
        order.status = 'DELIVERING';
        return apiError(409, 'INVALID_ORDER_STATUS');
      },
    });

    await user.click(await (await row(3)).findByRole('button', { name: '배달 출발' }));

    expect((await screen.findByRole('alert')).textContent).toContain('주문 상태가 바뀌었습니다');
    await (await row(3)).findByText('배달 중', { selector: '.chip' });
  });

  it('고객이 취소하면 새로고침하지 않아도 알림이 뜨고 취소로 바뀐다', async () => {
    const order = makeOrder();
    const { user, emit } = open([order], {
      'GET /api/order-reject-reasons': () => ({ body: [{ code: 'ETC', name: '기타', detailRequired: true }] }),
    });
    // 거절 사유를 고르던 중이어도 이미 취소된 주문의 입력창은 닫힘
    await user.click(await (await row(3)).findByRole('button', { name: '거절' }));
    await screen.findAllByRole('form', { name: '주문 #3 거절' });

    order.status = 'ORDER_CANCELLED';
    emit({
      notificationId: 9,
      type: 'ORDER_CANCELLED',
      orderId: 3,
      storeId: 7,
      amount: 18000,
      message: '서버 문구',
      occurredAt: '2026-12-23T12:05:00',
    });

    await screen.findByText('고객이 주문을 취소했어요 #3 · 치킨집 · ₩18,000');
    await waitFor(async () => expect((await row(3)).queryByRole('button', { name: '주문 수락' })).toBeNull());
    expect(screen.queryByRole('form')).toBeNull();
  });

  it('상태 필터를 누르면 그 상태의 주문만 보인다', async () => {
    const { user } = open([makeOrder(), makeOrder({ id: 4, status: 'COOKING' }), makeOrder({ id: 5, status: 'ORDER_REQUEST' })]);
    await row(3);

    const filters = within(screen.getByRole('group', { name: '주문 상태 필터' }));
    await user.click(filters.getByRole('button', { name: /조리 중\s*1/ }));

    await row(4);
    expect(screen.queryByRole('link', { name: '#3' })).toBeNull();
    expect(screen.queryByRole('link', { name: '#5' })).toBeNull();
  });

  it('거절은 사유를 고르고 필수 설명을 적어야 보내고, 보낸 뒤 거절로 표시한다', async () => {
    const order = makeOrder();
    const { user, sent } = open([order], {
      'GET /api/order-reject-reasons': () => ({ body: [{ code: 'ETC', name: '기타', detailRequired: true }] }),
      'PATCH /api/orders/3/reject': () => {
        order.status = 'ORDER_CANCELLED';
        order.rejection = { code: 'ETC', reason: '기타', detail: '가스 점검', rejectedAt: '2026-12-23T12:05:00' };
        return { status: 204 };
      },
    });

    await user.click(await (await row(3)).findByRole('button', { name: '거절' }));
    const form = within((await screen.findAllByRole('form', { name: '주문 #3 거절' }))[0]);
    await form.findByRole('option', { name: '기타' });
    await user.selectOptions(form.getByLabelText('거절 사유'), 'ETC');
    await user.click(form.getByRole('button', { name: '거절하고 환불' }));
    form.getByRole('alert');
    expect(sent).toEqual([]);

    await user.type(form.getByLabelText(/설명/), '가스 점검');
    await user.click(form.getByRole('button', { name: '거절하고 환불' }));

    await (await row(3)).findByText('거절', { selector: '.chip' });
    expect(sent).toEqual([{ route: 'PATCH /api/orders/3/reject', body: { reasonCode: 'ETC', detail: '가스 점검' } }]);
    await waitFor(() => expect(screen.queryByRole('form')).toBeNull());
  });
});
