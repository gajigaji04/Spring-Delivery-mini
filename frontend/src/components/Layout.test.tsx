// @vitest-environment jsdom
import { screen } from '@testing-library/react';
import { describe, it } from 'vitest';
import { App } from '../App';
import { apiError, renderApp } from '../test/renderApp';

describe('로그아웃', () => {
  for (const [name, reply, message] of [
    ['성공하면', { status: 204 }, /로그아웃되었습니다/],
    ['요청이 실패해도', apiError(500, null), /알리지 못했습니다/],
  ] as const) {
    it(`${name} 로그인 화면이 보인다`, async () => {
      const { user } = renderApp(<App />, {
        role: 'CUSTOMER',
        path: '*',
        url: '/stores',
        routes: {
          'GET /api/stores': () => ({ body: [] }),
          'GET /api/menus': () => ({ body: [] }),
          'GET /api/notifications/unread-count': () => ({ body: { unreadCount: 0 } }),
          'GET /api/users/demo-accounts': () => ({ body: [] }),
          'GET /api/users/social/providers': () => ({ body: [] }),
          'POST /api/users/logout': () => reply,
        },
      });

      await user.click(await screen.findByRole('button', { name: '계정 메뉴' }));
      await user.click(screen.getByRole('menuitem', { name: '로그아웃' }));
      await screen.findByLabelText(/아이디/, {}, { timeout: 4000 });
      await screen.findByText(message);
    });
  }
});
