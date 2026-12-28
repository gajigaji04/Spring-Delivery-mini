// @vitest-environment jsdom
import { screen } from '@testing-library/react';
import { describe, expect, it, vi } from 'vitest';
import { App } from '../App';
import { apiError, renderApp } from '../test/renderApp';

const routes = {
  'GET /api/stores': () => ({ body: [] }),
  'GET /api/menus': () => ({ body: [] }),
  'GET /api/notifications/unread-count': () => ({ body: { unreadCount: 0 } }),
  'GET /api/users/demo-accounts': () => ({ body: [] }),
  'GET /api/users/social/providers': () => ({ body: [] }),
};

describe('로그아웃', () => {
  // 한 번 받은 화면 코드는 파일 안에서 계속 남으므로 이 테스트가 맨 앞에 있어야 한다
  it('로그인 화면으로 바뀌는 동안 빈 화면이 없다', async () => {
    const { user } = renderApp(<App />, {
      role: 'CUSTOMER',
      path: '*',
      url: '/stores',
      routes: { ...routes, 'POST /api/users/logout': () => ({ status: 204 }) },
    });
    await user.click(await screen.findByRole('button', { name: '계정 메뉴' }));
    // 메뉴를 읽고 누르는 사이에 로그인 화면 코드를 받는다
    await vi.dynamicImportSettled();

    let blank = 0;
    const observer = new MutationObserver(() => {
      if (!document.querySelector('.app, .login')) blank += 1;
    });
    observer.observe(document.body, { childList: true, subtree: true });
    await user.click(screen.getByRole('menuitem', { name: '로그아웃' }));
    await screen.findByLabelText(/아이디/, {}, { timeout: 4000 });
    observer.disconnect();

    expect(blank).toBe(0);
  });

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
          ...routes,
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
