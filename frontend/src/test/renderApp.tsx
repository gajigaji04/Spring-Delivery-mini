import { cleanup, render } from '@testing-library/react';
import { userEvent } from '@testing-library/user-event';
import type { ReactElement } from 'react';
import { MemoryRouter, Route, Routes } from 'react-router-dom';
import { afterEach, expect, vi } from 'vitest';
import type { MyInfo, OrderDetail, OwnerOrderEvent, Role } from '../api/types';
import { AuthProvider } from '../auth/AuthContext';
import { tokenStore } from '../auth/tokenStore';
import { CartProvider } from '../cart/CartContext';
import { ToastProvider } from '../components/Toast';
import { OwnerProvider } from '../owner/OwnerContext';

/*
 * 화면 테스트 도구 (React Testing Library) — 테스트 파일 첫 줄에 `// @vitest-environment jsdom` 필요
 * 가짜로 바꾸는 것은 fetch뿐 → 로그인 복구·API 클라이언트·OwnerContext·토스트는 실제 코드가 함께 돈다
 */

export interface Reply {
  status?: number;
  body?: unknown;
  headers?: Record<string, string>;
}
type Handler = (request: { body: unknown; query: URLSearchParams }) => Reply;

/** 키는 `메서드 경로` (쿼리 제외). 예: 'GET /api/orders/3' */
export type FakeRoutes = Record<string, Handler>;

let unexpected: string[] = [];

afterEach(() => {
  // vitest의 globals를 켜지 않아 자동 정리가 돌지 않음 → 직접
  cleanup();
  vi.unstubAllGlobals();
  // 화면이 닫힌 뒤 늦게 나가는 요청이 진짜 fetch로 가면 연결 실패 → 서버 깨우기 요청이 다음 테스트에 섞여 가끔 실패함
  vi.stubGlobal('fetch', async () => new Response(null, { status: 404 }));
  vi.useRealTimers();
  tokenStore.clear();
  localStorage.clear();
  sessionStorage.clear();
  const seen = unexpected;
  unexpected = [];
  // 화면이 준비하지 않은 API를 부르면 실패로 처리 (오류 화면을 보며 통과하는 일이 없도록)
  expect(seen, '테스트에 없는 API 요청').toEqual([]);
});

function respond({ status = 200, body, headers = {} }: Reply): Response {
  return new Response(body === undefined ? null : JSON.stringify(body), {
    status,
    headers: { 'Content-Type': 'application/json', ...headers },
  });
}

/** 서버 공통 오류 응답 */
export function apiError(status: number, code: string | null, message = '서버 문구'): Reply {
  return { status, body: { status, code, message, traceId: 'trace-1' } };
}

export interface SentRequest {
  route: string;
  body: unknown;
}

/**
 * 로그인된 회원으로 화면을 그림. path는 라우트 모양, url은 실제 주소.
 * sent에는 화면이 보낸 요청 중 조회(GET)를 뺀 것만 순서대로 쌓임
 */
export function renderApp(
  element: ReactElement,
  { role, storeIds = [], path = '/', url = path, routes }: { role: Role; storeIds?: number[]; path?: string; url?: string; routes: FakeRoutes },
) {
  const me: MyInfo = {
    id: 1,
    username: 'tester',
    role,
    createdAt: '2026-12-01T10:00:00',
    storeIds,
    email: null,
    hasPassword: true,
    demoAccount: false,
    emailVerified: false,
    pendingEmail: null,
  };
  const all: FakeRoutes = {
    'POST /api/users/refresh': () => ({ body: { accessToken: 'test-token', tokenType: 'Bearer', expiresIn: 900 } }),
    'GET /api/users/me': () => ({ body: me }),
    ...routes,
  };
  const sent: SentRequest[] = [];
  let stream: ReadableStreamDefaultController<Uint8Array> | undefined;

  vi.stubGlobal('fetch', async (input: RequestInfo | URL, init: RequestInit = {}) => {
    const url = new URL(String(input));
    const route = `${init.method ?? 'GET'} ${url.pathname}`;
    // 실시간 알림은 열린 연결로 둠, 이벤트는 테스트가 emit으로 보냄 (연결 관리는 orderStreamController.test.ts에서 검사)
    if (route === 'GET /api/owner/order-events') {
      const body = new ReadableStream<Uint8Array>({
        start(controller) {
          stream = controller;
          controller.enqueue(new TextEncoder().encode('event:connected\ndata:ok\n\n'));
          init.signal?.addEventListener('abort', () => {
            if (stream === controller) stream = undefined;
            controller.error(new DOMException('중단', 'AbortError'));
          });
        },
      });
      return new Response(body, { headers: { 'Content-Type': 'text/event-stream' } });
    }
    const body = typeof init.body === 'string' ? (JSON.parse(init.body) as unknown) : undefined;
    if (init.method && init.method !== 'GET' && !route.endsWith('/refresh')) sent.push({ route, body });
    const handler = all[route];
    if (!handler) {
      unexpected.push(route);
      return respond(apiError(404, null, `준비하지 않은 요청: ${route}`));
    }
    return respond(handler({ body, query: url.searchParams }));
  });

  render(
    <MemoryRouter initialEntries={[url]}>
      <ToastProvider>
        <AuthProvider>
          <CartProvider>
            <OwnerProvider>
              <Routes>
                <Route path={path} element={element} />
              </Routes>
            </OwnerProvider>
          </CartProvider>
        </AuthProvider>
      </ToastProvider>
    </MemoryRouter>,
  );
  /** 서버가 사장님 화면으로 실시간 주문 알림을 보냄 */
  const emit = (event: OwnerOrderEvent) => {
    if (!stream) throw new Error('실시간 알림이 연결되지 않았습니다');
    stream.enqueue(new TextEncoder().encode(`event:order\ndata:${JSON.stringify(event)}\n\n`));
  };
  return { user: userEvent.setup(), sent, emit };
}

export function makeOrder(overrides: Partial<OrderDetail> = {}): OrderDetail {
  return {
    id: 3,
    storeId: 7,
    storeName: '치킨집',
    items: [{ menuId: 1, menuName: '후라이드', unitPrice: 18000, quantity: 1, linePrice: 18000 }],
    totalPrice: 18000,
    deliveryAddress: '서울 강남구 테헤란로 1',
    zipCode: null,
    roadAddress: null,
    detailAddress: null,
    deliveryRequest: null,
    status: 'PAYMENT_COMPLETED',
    createdAt: '2026-12-23T12:00:00',
    updatedAt: '2026-12-23T12:00:00',
    deliveredAt: null,
    rejection: null,
    payment: null,
    ...overrides,
  };
}
