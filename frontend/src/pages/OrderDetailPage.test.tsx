// @vitest-environment jsdom
import { act, screen } from '@testing-library/react';
import { describe, expect, it, vi } from 'vitest';
import type { OrderDetail, OrderStatus, Role } from '../api/types';
import { ORDER_POLL_MS } from '../orders/orderLive';
import { apiError, makeOrder, renderApp, type FakeRoutes } from '../test/renderApp';
import OrderDetailPage from './OrderDetailPage';

function open(role: Role, order: OrderDetail, routes: FakeRoutes = {}) {
  return renderApp(<OrderDetailPage />, {
    role,
    path: '/orders/:id',
    url: `/orders/${order.id}`,
    routes: {
      [`GET /api/orders/${order.id}`]: () => ({ body: order }),
      'GET /api/payments/toss/config': () => ({ body: { enabled: false, clientKey: null, mode: 'real' } }),
      ...routes,
    },
  });
}

const buttons = () => screen.queryAllByRole('button').map((b) => b.textContent);

describe('주문 상세 화면', () => {
  it.each<[OrderStatus, string[]]>([
    ['ORDER_REQUEST', ['카드 결제', '주문 취소']],
    ['PAYMENT_COMPLETED', ['주문 취소']],
    ['ORDER_ACCEPTED', []],
    ['COOKING', []],
    ['DELIVERING', []],
    ['DELIVERY_COMPLETED', []],
  ])('고객은 %s에서 %j 버튼만 본다', async (status, expected) => {
    open('CUSTOMER', makeOrder({ status }));
    await screen.findByRole('heading', { name: /주문 #3/ });
    if (expected.length) await screen.findByRole('button', { name: expected[0] });
    expect(buttons()).toEqual(expected);
  });

  it.each<[OrderStatus, string[]]>([
    ['ORDER_REQUEST', []],
    ['PAYMENT_COMPLETED', ['주문 수락', '거절']],
    ['ORDER_ACCEPTED', ['조리 시작']],
    ['COOKING', ['배달 출발']],
    ['DELIVERING', ['배달 완료']],
    ['DELIVERY_COMPLETED', []],
  ])('사장님은 %s에서 %j 버튼만 본다', async (status, expected) => {
    open('OWNER', makeOrder({ status }));
    await screen.findByRole('heading', { name: /주문 #3/ });
    expect(buttons()).toEqual(expected);
  });

  it('취소하는 사이 매장이 수락했으면 안내하고 취소 버튼을 없앤다', async () => {
    const order = makeOrder();
    const { user } = open('CUSTOMER', order, {
      'PATCH /api/orders/3/cancel': () => {
        order.status = 'ORDER_ACCEPTED';
        return apiError(409, 'ORDER_NOT_CANCELLABLE');
      },
    });

    await user.click(await screen.findByRole('button', { name: '주문 취소' }));

    await screen.findByText(/매장이 주문을 수락해 취소할 수 없습니다/);
    await screen.findByText('주문 수락');
    expect(buttons()).toEqual([]);
  });

  describe('토스 결제창이 이동 없이 오류를 돌려줄 때', () => {
    // 가짜 결제창은 실패 주소로 이동하므로 이 경로는 여기서만 확인한다
    async function payWith(rejection: unknown) {
      const requestPayment = vi.fn().mockRejectedValue(rejection);
      vi.stubGlobal('TossPayments', () => ({ payment: () => ({ requestPayment }) }));
      const { user } = open('CUSTOMER', makeOrder({ status: 'ORDER_REQUEST' }), {
        'GET /api/payments/toss/config': () => ({ body: { enabled: true, clientKey: 'test_ck_x', mode: 'REAL' } }),
        'POST /api/payments/toss/checkout': () => ({
          body: { clientKey: 'test_ck_x', customerKey: 'cust_x', tossOrderId: 'order-3-x', amount: 18000, orderName: '후라이드' },
        }),
      });
      await user.click(await screen.findByRole('button', { name: '토스페이먼츠로 결제 (테스트)' }));
      return { user, requestPayment };
    }

    it('고객이 창을 닫으면 취소로 안내하고 다시 결제할 수 있다', async () => {
      const { user, requestPayment } = await payWith({ code: 'USER_CANCEL', message: '취소되었습니다.' });

      await screen.findByText('결제를 취소했습니다. 결제되지 않았습니다.');
      expect(screen.queryByRole('alert')).toBeNull();

      await user.click(screen.getByRole('button', { name: '토스페이먼츠로 결제 (테스트)' }));
      expect(requestPayment).toHaveBeenCalledTimes(2);
    });

    it('취소가 아닌 오류는 토스가 준 이유를 보여 준다', async () => {
      await payWith({ code: 'NOT_SUPPORTED_METHOD', message: '지원되지 않는 결제수단입니다.' });

      await screen.findByText('결제하지 못했습니다: 지원되지 않는 결제수단입니다.');
    });

    it('코드가 없는 오류는 네트워크 오류로 안내한다', async () => {
      await payWith(new TypeError('Failed to fetch'));

      expect((await screen.findByRole('alert')).textContent).toContain('네트워크 오류');
    });
  });

  it('고객 화면은 사장님이 처리하면 새로고침 없이 바뀌고, 배달이 끝나면 다시 조회하지 않는다', async () => {
    vi.useFakeTimers({ shouldAdvanceTime: true });
    const order = makeOrder({ status: 'COOKING' });
    let loads = 0;
    open('CUSTOMER', order, {
      'GET /api/orders/3': () => {
        loads++;
        return { body: order };
      },
    });
    await screen.findByText('조리 중');

    order.status = 'DELIVERY_COMPLETED';
    await act(() => vi.advanceTimersByTimeAsync(ORDER_POLL_MS));
    await screen.findByText('배달 완료');

    const settled = loads;
    await act(() => vi.advanceTimersByTimeAsync(ORDER_POLL_MS * 3));
    expect(loads).toBe(settled);
  });
});
