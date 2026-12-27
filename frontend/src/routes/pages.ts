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

export const pages = Object.fromEntries(
  Object.entries(loaders).map(([name, load]) => [name, lazy(load)]),
) as unknown as Record<PageName, ReturnType<typeof lazy>>;

export function preloadPage(name: PageName): void {
  // 실패해도 실제 이동 때 다시 받으므로 무시
  loaders[name]().catch(() => undefined);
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
