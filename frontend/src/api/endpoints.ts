import type { AddressInput } from '../address/validateAddress';
import type { DemoAccount } from '../auth/demoAccounts';
import type { OwnerTransition } from '../orders/orderFlow';
import { ApiError, get, getPage, request } from './client';
import type {
  CodeGroup,
  CommonCode,
  AdminPayment,
  AdminSettlement,
  Menu,
  MyInfo,
  Notification,
  Order,
  OrderDetail,
  OutboxEvent,
  OutboxStatus,
  OwnerApplication,
  OwnerApplicationStatus,
  Payment,
  PaymentAttempt,
  PaymentRefund,
  PaymentStatus,
  MismatchStatus,
  ReconciliationKind,
  ReconciliationMismatch,
  ReconciliationRun,
  SettlementStatus,
  Settlement,
  Store,
  TokenResponse,
  TossCheckout,
  TossConfig,
  HistoryItem,
  HistoryType,
  RejectReason,
  SalesStatistics,
  SearchResult,
} from './types';

// 기준은 docs/api.md
export const authApi = {
  // 가입은 항상 고객이다. 이메일은 비우면 보내지 않는다
  signup: (username: string, password: string, email?: string) =>
    request('/api/users/signup', {
      method: 'POST',
      body: { username, password, ...(email ? { email } : {}) },
      auth: false,
    }),
  login: async (username: string, password: string) =>
    (
      await request<TokenResponse>('/api/users/login', {
        method: 'POST',
        body: { username, password },
        auth: false,
        withCredentials: true,
      })
    ).data,
  // 데모가 꺼진 배포에서는 빈 배열이다
  demoAccounts: () => get<DemoAccount[]>('/api/users/demo-accounts', undefined, false),
  demoAdminLogin: async () =>
    (
      await request<TokenResponse>('/api/users/demo-login/admin', {
        method: 'POST',
        auth: false,
        withCredentials: true,
      })
    ).data,
  logout: () => request('/api/users/logout', { method: 'POST', auth: false, withCredentials: true }),
  me: () => get<MyInfo>('/api/users/me'),
  // Refresh 쿠키를 함께 보내야 서버가 지금 기기의 로그인만 남긴다
  changePassword: (newPassword: string, currentPassword?: string) =>
    request('/api/users/me/password', {
      method: 'PATCH',
      body: { newPassword, ...(currentPassword ? { currentPassword } : {}) },
      withCredentials: true,
    }),
  changeEmail: async (email: string, currentPassword?: string) =>
    (
      await request<MyInfo>('/api/users/me/email', {
        method: 'PATCH',
        body: { email, ...(currentPassword ? { currentPassword } : {}) },
      })
    ).data,
  // 메일 링크의 토큰으로 인증한다. 로그인하지 않아도 된다
  confirmEmailVerification: (token: string) =>
    request('/api/users/email-verification/confirm', { method: 'POST', body: { token }, auth: false }),
  // 가입 여부와 관계없이 202
  requestPasswordReset: (email: string) =>
    request('/api/users/password-reset', { method: 'POST', body: { email }, auth: false }),
  confirmPasswordReset: (token: string, newPassword: string) =>
    request('/api/users/password-reset/confirm', { method: 'POST', body: { token, newPassword }, auth: false }),
};

export const storeApi = {
  list: (page: number, size = 20) => getPage<Store>('/api/stores', { page, size }, false),
  get: (id: number) => get<Store>(`/api/stores/${id}`, undefined, false),
  create: async (name: string) => (await request<Store>('/api/stores', { method: 'POST', body: { name } })).data,
  // 모두 바꾸므로 소개를 비우면 지워진다
  update: async (id: number, body: { name: string; description: string }) =>
    (await request<Store>(`/api/stores/${id}`, { method: 'PUT', body })).data,
  orders: (id: number, page: number, size = 20) => getPage<Order>(`/api/stores/${id}/orders`, { page, size }),
};

export const menuApi = {
  // 서버에 매장 필터가 없어 화면에서 storeId로 거른다
  list: (page: number, size = 100) => getPage<Menu>('/api/menus', { page, size }, false),
  // 없거나 삭제된 메뉴는 404
  get: (id: number) => get<Menu>(`/api/menus/${id}`, undefined, false),
  create: async (body: { storeId: number; name: string; price: number; description?: string }) =>
    (await request<Menu>('/api/menus', { method: 'POST', body })).data,
  update: async (id: number, body: { name: string; price: number; description?: string }) =>
    (await request<Menu>(`/api/menus/${id}`, { method: 'PUT', body })).data,
  remove: (id: number) => request(`/api/menus/${id}`, { method: 'DELETE' }),
};

export const orderApi = {
  // keyset: 첫 페이지는 afterId 없이, 다음은 X-Next-After-Id 값 (뒤 페이지도 응답 시간 일정)
  list: (afterId: number | null, size = 20) => getPage<Order>('/api/orders', { afterId: afterId ?? undefined, size }),
  get: (id: number) => get<OrderDetail>(`/api/orders/${id}`),
  // 상세 주소와 요청사항은 비면 보내지 않는다.
  // 같은 idempotencyKey로 다시 보내면 서버가 이미 만든 주문을 돌려준다
  create: async (
    items: { menuId: number; quantity: number }[],
    address: AddressInput,
    deliveryRequest: string,
    idempotencyKey: string,
  ) =>
    (
      await request<Order>('/api/orders', {
        method: 'POST',
        body: {
          items,
          zipCode: address.zipCode,
          roadAddress: address.roadAddress,
          detailAddress: address.detailAddress || undefined,
          deliveryRequest: deliveryRequest || undefined,
        },
        headers: { 'Idempotency-Key': idempotencyKey },
      })
    ).data,
  cancel: (id: number) => request(`/api/orders/${id}/cancel`, { method: 'PATCH' }),
  /** 수락 대기 주문만 거절할 수 있고 결제는 서버가 취소한다 */
  rejectReasons: () => get<RejectReason[]>('/api/order-reject-reasons'),
  reject: (id: number, reasonCode: string, detail: string) =>
    request(`/api/orders/${id}/reject`, { method: 'PATCH', body: { reasonCode, detail: detail || undefined } }),
  changeStatus: (id: number, status: OwnerTransition) =>
    request(`/api/orders/${id}/status`, { method: 'PATCH', body: { status } }),
};

export const paymentApi = {
  pay: async (orderId: number, idempotencyKey: string) =>
    (
      await request<Payment>('/api/payments', {
        method: 'POST',
        body: { orderId, paymentMethod: 'CARD' },
        headers: { 'Idempotency-Key': idempotencyKey },
      })
    ).data,
  list: (page: number, size = 20) => getPage<Payment>('/api/payments', { page, size }),
  get: (id: number) => get<Payment>(`/api/payments/${id}`),
};

/** 토스페이먼츠 결제 */
export const tossApi = {
  config: () => get<TossConfig>('/api/payments/toss/config'),
  checkout: async (orderId: number) =>
    (await request<TossCheckout>('/api/payments/toss/checkout', { method: 'POST', body: { orderId } })).data,
  /** 새로 고치거나 재시도해도 승인이 한 번만 되도록 토스 주문번호를 Idempotency-Key로 쓴다 */
  confirm: async (params: { orderId: number; paymentKey: string; tossOrderId: string; amount: number }) =>
    (
      await request<Payment>('/api/payments/toss/confirm', {
        method: 'POST',
        body: params,
        headers: { 'Idempotency-Key': params.tossOrderId },
      })
    ).data,
};

/** 서버가 가짜 PG 모드일 때만 있다 */
export type FakeTossScenario = 'SUCCESS' | 'CARD_REJECTED' | 'RESPONSE_LOST' | 'PG_DELAYED';
export const fakeTossApi = {
  authorize: async (tossOrderId: string, amount: number, scenario: FakeTossScenario) =>
    (
      await request<{ paymentKey: string }>('/api/payments/fake-toss/authorize', {
        method: 'POST',
        body: { tossOrderId, amount, scenario },
      })
    ).data,
};

export const notificationApi = {
  list: (page: number, size = 20) => getPage<Notification>('/api/notifications', { page, size }),
  unreadCount: () => get<{ unreadCount: number }>('/api/notifications/unread-count'),
  markRead: (id: number) => request(`/api/notifications/${id}/read`, { method: 'PATCH' }),
};

export const settlementApi = {
  mine: (q: { storeId?: number; status?: SettlementStatus; from?: string; to?: string; page: number; size?: number }) =>
    getPage<Settlement>('/api/settlements', { ...q, size: q.size ?? 20 }),
};

export const ownerApplicationApi = {
  apply: async (businessName: string) =>
    (await request<OwnerApplication>('/api/owner-applications', { method: 'POST', body: { businessName } })).data,
  /** 신청 내역이 없으면 null (서버 404) */
  mine: async (): Promise<OwnerApplication | null> => {
    try {
      return await get<OwnerApplication>('/api/owner-applications/me');
    } catch (e) {
      if (e instanceof ApiError && e.status === 404) return null;
      throw e;
    }
  },
};

export const adminApi = {
  // 데모가 꺼진 배포에서는 404, 1분 안에 다시 부르면 429
  resetDemoData: async () =>
    (await request<{ resetAt: string }>('/api/admin/demo-data/reset', { method: 'POST' })).data,
  ownerApplications: (status: OwnerApplicationStatus, page: number, size = 20) =>
    getPage<OwnerApplication>('/api/admin/owner-applications', { status, page, size }),
  approveOwner: async (id: number) =>
    (await request<OwnerApplication>(`/api/admin/owner-applications/${id}/approve`, { method: 'PATCH' })).data,
  rejectOwner: async (id: number, reason: string) =>
    (await request<OwnerApplication>(`/api/admin/owner-applications/${id}/reject`, { method: 'PATCH', body: { reason } }))
      .data,
  payments: (status: PaymentStatus | undefined, page: number, size = 20) =>
    getPage<AdminPayment>('/api/admin/payments', { status, page, size }),
  /** 남은 금액을 모두 환불한다. 두 번 보내면 서버가 409로 막는다 */
  refundAll: async (id: number) =>
    (await request<Payment>(`/api/admin/payments/${id}/refund`, { method: 'PATCH' })).data,
  /** 같은 idempotencyKey로 다시 보내면 서버가 이미 처리한 환불을 돌려준다 */
  refundPart: async (id: number, amount: number, reason: string, idempotencyKey: string) =>
    (
      await request<PaymentRefund>(`/api/admin/payments/${id}/refunds`, {
        method: 'POST',
        body: { amount, reason: reason || undefined },
        headers: { 'Idempotency-Key': idempotencyKey },
      })
    ).data,
  settlements: (date: string, status?: SettlementStatus) =>
    get<AdminSettlement[]>('/api/admin/settlements', { date, status }),
  /** 정산이 없으면 null */
  latestSettlementDate: async () => (await get<{ date: string | null }>('/api/admin/settlements/latest-date')).date,
  confirm: async (id: number) =>
    (await request<AdminSettlement>(`/api/admin/settlements/${id}/confirm`, { method: 'PATCH' })).data,
  pay: async (id: number) =>
    (await request<AdminSettlement>(`/api/admin/settlements/${id}/pay`, { method: 'PATCH' })).data,
  outboxEvents: (status: OutboxStatus, page: number, size = 20) =>
    getPage<OutboxEvent>('/api/admin/outbox-events', { status, page, size }),
  republish: async (id: number) =>
    (await request<OutboxEvent>(`/api/admin/outbox-events/${id}/republish`, { method: 'POST' })).data,
  // 대사
  mismatches: (status: MismatchStatus, page: number, size = 20) =>
    getPage<ReconciliationMismatch>('/api/admin/reconciliations/mismatches', { status, page, size }),
  closeMismatch: (id: number, note: string) =>
    request<void>(`/api/admin/reconciliations/mismatches/${id}/close`, { method: 'PATCH', body: { note } }),
  reconciliationRuns: (page: number, size = 20) =>
    getPage<ReconciliationRun>('/api/admin/reconciliations', { page, size }),
  /** 토스 조회에 실패하면 오류가 아니라 status가 FAILED인 기록이 온다 */
  runReconciliation: async (kind: ReconciliationKind, date: string) =>
    (await request<ReconciliationRun>(`/api/admin/reconciliations?kind=${kind}&date=${date}`, { method: 'POST' })).data,
  reviewAttempts: (page: number, size = 20) =>
    getPage<PaymentAttempt>('/api/admin/payment-attempts', { status: 'NEEDS_REVIEW', page, size }),
  recheckAttempt: (id: number) => request<PaymentAttempt>(`/api/admin/payment-attempts/${id}/recheck`, { method: 'PATCH' }),
  closeAttempt: (id: number, note: string) =>
    request<PaymentAttempt>(`/api/admin/payment-attempts/${id}/close`, { method: 'PATCH', body: { note } }),
};

// backoffice는 다른 앱이지만 토큰은 기존 앱이 발급한 것을 쓴다
const CODE_GROUPS = '/api/backoffice/code-groups';
const backoffice = async <T>(path: string, method: 'GET' | 'POST' | 'PUT' = 'GET', body?: unknown): Promise<T> =>
  (await request<T>(path, { method, body, baseUrl: '' })).data;

export const backofficeApi = {
  search: (q: string) => backoffice<SearchResult>(`/api/backoffice/search?q=${encodeURIComponent(q)}`),
  /** 최신순 20건씩. type이 빈 문자열이면 전체 */
  histories: (type: HistoryType | '', page: number) =>
    backoffice<{ items: HistoryItem[]; hasNext: boolean }>(
      `/api/backoffice/histories?page=${page}${type ? `&type=${type}` : ''}`,
    ),
  /** from·to 모두 포함 (yyyy-MM-dd), 최대 90일 */
  sales: (from: string, to: string) =>
    backoffice<SalesStatistics>(`/api/backoffice/statistics/sales?from=${from}&to=${to}`),
  codeGroups: () => backoffice<CodeGroup[]>(CODE_GROUPS),
  createCodeGroup: (body: { groupCode: string; name: string; description: string | null }) =>
    backoffice<CodeGroup>(CODE_GROUPS, 'POST', body),
  codes: (groupCode: string) => backoffice<CommonCode[]>(`${CODE_GROUPS}/${groupCode}/codes`),
  createCode: (groupCode: string, body: { code: string; name: string; sortOrder: number }) =>
    backoffice<CommonCode>(`${CODE_GROUPS}/${groupCode}/codes`, 'POST', body),
  updateCode: (
    groupCode: string,
    code: string,
    body: { name: string; sortOrder: number; enabled: boolean; version: number },
  ) => backoffice<CommonCode>(`${CODE_GROUPS}/${groupCode}/codes/${code}`, 'PUT', body),
};
