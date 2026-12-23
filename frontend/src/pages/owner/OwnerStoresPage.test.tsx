// @vitest-environment jsdom
import { screen } from '@testing-library/react';
import { describe, expect, it } from 'vitest';
import type { Store } from '../../api/types';
import { apiError, renderApp, type Reply } from '../../test/renderApp';
import OwnerStoresPage from './OwnerStoresPage';

function open(update: (store: Store, body: { name: string; description: string }) => Reply) {
  const store: Store = {
    id: 7, name: '치킨집', description: '바삭해요', ownerId: 1, createdAt: '2026-12-01T10:00:00', updatedAt: '2026-12-01T10:00:00',
  };
  return renderApp(<OwnerStoresPage />, {
    role: 'OWNER',
    storeIds: [7],
    routes: {
      'GET /api/stores/7': () => ({ body: store }),
      'GET /api/stores/7/orders': () => ({ body: [] }),
      'PUT /api/stores/7': ({ body }) => update(store, body as { name: string; description: string }),
    },
  });
}

describe('내 매장 화면 — 가게 정보 수정', () => {
  it('지금 값을 채워 보여 주고, 저장하면 새 이름으로 바뀐다', async () => {
    const { user, sent } = open((store, body) => {
      Object.assign(store, { name: body.name, description: body.description || null });
      return { body: store };
    });

    await user.click(await screen.findByRole('button', { name: '정보 수정' }));
    const name = screen.getByDisplayValue('치킨집');
    await user.clear(name);
    await user.type(name, '새 치킨집');
    await user.clear(screen.getByDisplayValue('바삭해요'));
    await user.click(screen.getByRole('button', { name: '저장' }));

    await screen.findByText('새 치킨집');
    screen.getByText('가게 정보를 저장했어요');
    screen.getByText(/가게 소개가 없어요/);
    expect(sent).toEqual([{ route: 'PUT /api/stores/7', body: { name: '새 치킨집', description: '' } }]);
  });

  it('저장에 실패하면 입력한 값을 그대로 두고 다시 저장할 수 있다', async () => {
    const { user } = open(() => apiError(500, null));

    await user.click(await screen.findByRole('button', { name: '정보 수정' }));
    await user.type(screen.getByDisplayValue('치킨집'), ' 2호점');
    await user.click(screen.getByRole('button', { name: '저장' }));

    await screen.findByText(/trace-1/);
    screen.getByDisplayValue('치킨집 2호점');
    expect(screen.getByRole<HTMLButtonElement>('button', { name: '저장' }).disabled).toBe(false);
  });
});
