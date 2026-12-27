// @vitest-environment jsdom
import { screen } from '@testing-library/react';
import { describe, expect, it } from 'vitest';
import type { Menu } from '../api/types';
import { browserCartStorage, saveCart } from '../cart/cartStorage';
import { apiError, renderApp } from '../test/renderApp';
import CartPage from './CartPage';

const menu = (id: number, name: string, price: number) => ({ id, storeId: 7, name, price }) as Menu;

describe('장바구니 화면', () => {
  it('판매가 끝난 메뉴는 합계에서 빼고 주문을 막는다', async () => {
    saveCart(browserCartStorage(), 1, [
      { menu: menu(1, '후라이드', 18000), quantity: 2 },
      { menu: menu(2, '치즈볼', 5000), quantity: 1 },
    ]);
    renderApp(<CartPage />, {
      role: 'CUSTOMER',
      path: '/cart',
      routes: {
        'GET /api/menus/1': () => ({ body: menu(1, '후라이드', 18000) }),
        'GET /api/menus/2': () => apiError(404, 'MENU_NOT_FOUND'),
      },
    });

    await screen.findByText(/판매가 끝난 메뉴가 있어요/);
    expect(screen.getByText(/^합계/).textContent).toContain('36,000');
    expect((screen.getByRole('button', { name: '주문하기' }) as HTMLButtonElement).disabled).toBe(true);
  });
});
