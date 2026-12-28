// @vitest-environment jsdom
import { Suspense } from 'react';
import { renderToString } from 'react-dom/server';
import { MemoryRouter } from 'react-router-dom';
import { expect, it, vi } from 'vitest';
import { pages, preloadPage } from './pages';

const Page = pages.notFound;

// renderToString은 기다리지 않고 한 번만 그리므로 첫 렌더에서 대기 화면으로 빠지는지 그대로 드러난다
const firstRender = () =>
  renderToString(
    <MemoryRouter>
      <Suspense fallback="대기 화면">
        <Page />
      </Suspense>
    </MemoryRouter>,
  );

it('미리 받은 화면은 대기 화면 없이 첫 렌더에 바로 나온다', async () => {
  preloadPage('notFound');
  await vi.dynamicImportSettled();

  expect(firstRender()).not.toContain('대기 화면');
});
