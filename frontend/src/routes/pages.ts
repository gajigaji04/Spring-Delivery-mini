import { lazy, type ComponentType } from 'react';

type PageModule = Promise<{ default: ComponentType }>;

// 화면마다 처음 들어갈 때 코드를 받는다. 미리 불러 두면 이동할 때 기다리지 않는다
const loaders = {
  landing: () => import('../pages/LandingPage'),
  stores: () => import('../pages/StoresPage'),
  storeDetail: () => import('../pages/StoreDetailPage'),
  login: () => import('../pages/LoginPage'),
  signup: () => import('../pages/SignupPage'),
  oauthCallback: () => import('../pages/OAuthCallbackPage'),
  passwordReset: () => import('../pages/PasswordResetPage'),
  emailVerification: () => import('../pages/EmailVerificationPage'),
  cart: () => import('../pages/CartPage'),
  orders: () => import('../pages/OrdersPage'),
  orderDetail: () => import('../pages/OrderDetailPage'),
  payments: () => import('../pages/PaymentsPage'),
  tossSuccess: () => import('../pages/TossSuccessPage'),
  tossFail: () => import('../pages/TossFailPage'),
  fakeTossCheckout: () => import('../pages/FakeTossCheckoutPage'),
  notifications: () => import('../pages/NotificationsPage'),
  me: () => import('../pages/MePage'),
  ownerHome: () => import('../pages/owner/OwnerHomePage'),
  ownerOrders: () => import('../pages/owner/OwnerOrdersPage'),
  ownerStores: () => import('../pages/owner/OwnerStoresPage'),
  ownerSettlements: () => import('../pages/owner/OwnerSettlementsPage'),
  adminSettlements: () => import('../pages/admin/AdminSettlementsPage'),
  adminPayments: () => import('../pages/admin/AdminPaymentsPage'),
  adminReconciliation: () => import('../pages/admin/AdminReconciliationPage'),
  adminOutbox: () => import('../pages/admin/AdminOutboxPage'),
  adminOwnerApplications: () => import('../pages/admin/AdminOwnerApplicationsPage'),
  adminLookup: () => import('../pages/admin/AdminLookupPage'),
  adminStatistics: () => import('../pages/admin/AdminStatisticsPage'),
  adminCodes: () => import('../pages/admin/AdminCodesPage'),
  notFound: () => import('../pages/NotFoundPage'),
} satisfies Record<string, () => PageModule>;

export type PageName = keyof typeof loaders;

const loaded = new Map<PageName, { default: ComponentType }>();

function loadPage(name: PageName): PageModule {
  return loaders[name]().then((module) => {
    loaded.set(name, module);
    return module;
  });
}

/**
 * 이미 받은 화면은 기다리지 않고 바로 넘긴다.
 * Promise로 넘기면 받아 둔 화면도 첫 렌더에서 대기 화면으로 빠지고, React가 그 상태를 약 300ms 유지해 빈 화면이 보인다
 */
function loadForRender(name: PageName): PageModule {
  const module = loaded.get(name);
  if (!module) return loadPage(name);
  return { then: (resolve: (m: { default: ComponentType }) => void) => resolve(module) } as unknown as PageModule;
}

export const pages = Object.fromEntries(
  (Object.keys(loaders) as PageName[]).map((name) => [name, lazy(() => loadForRender(name))]),
) as unknown as Record<PageName, ReturnType<typeof lazy>>;

export function preloadPage(name: PageName): void {
  // 실패해도 실제 이동 때 다시 받으므로 무시
  loadPage(name).catch(() => undefined);
}

/** 브라우저가 한가할 때 다음에 갈 만한 화면을 미리 받는다 */
export function preloadWhenIdle(names: PageName[]): () => void {
  const run = () => names.forEach(preloadPage);
  if ('requestIdleCallback' in window) {
    const id = window.requestIdleCallback(run, { timeout: 3000 });
    return () => window.cancelIdleCallback(id);
  }
  const t = setTimeout(run, 1500);
  return () => clearTimeout(t);
}
