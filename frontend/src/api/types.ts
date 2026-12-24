// 백엔드 응답 형식 — 기준은 docs/api.md. 날짜·시각은 Asia/Seoul 기준 문자열(ISO, 오프셋 없음)
export type Role = 'CUSTOMER' | 'OWNER' | 'ADMIN';

export type OrderStatus =
  | 'ORDER_REQUEST'
  | 'PAYMENT_COMPLETED'
  | 'ORDER_ACCEPTED'
  | 'COOKING'
  | 'DELIVERING'
  | 'DELIVERY_COMPLETED'
  | 'ORDER_CANCELLED';

export type PaymentStatus = 'COMPLETED' | 'CANCELLED' | 'PARTIALLY_REFUNDED' | 'REFUNDED';
export type SettlementStatus = 'PENDING' | 'CONFIRMED' | 'PAID';
export type OutboxStatus = 'PENDING' | 'PUBLISHED' | 'FAILED';

export interface TokenResponse {
  accessToken: string;
  tokenType: 'Bearer';
  expiresIn: number;
}

export interface MyInfo {
  id: number;
  username: string;
  role: Role;
  createdAt: string;
  storeIds: number[];
  /** 비밀번호 찾기 메일 주소 (V23), 없으면 null */
  email: string | null;
  /** false면 소셜 전용 회원 — 현재 비밀번호 없이 비밀번호를 설정 */
  hasPassword: boolean;
  /** 공개 데모 계정 — 비밀번호·이메일 변경 불가 */
  demoAccount: boolean;
  /** email이 인증된 주소인지 (V24) — false면 비밀번호 찾기에 쓸 수 없음 */
  emailVerified: boolean;
  /** 인증 메일을 보내고 링크를 기다리는 주소 (V24), 없으면 null — 인증 전까지 email은 그대로 */
  pendingEmail: string | null;
}

export interface Store {
  id: number;
  name: string;
  /** 가게 소개 (V30), 없으면 null */
  description: string | null;
  ownerId: number;
  createdAt: string;
  updatedAt: string;
}

export interface Menu {
  id: number;
  storeId: number;
  name: string;
  price: number;
  description: string | null;
  createdAt: string;
  updatedAt: string;
}

export interface OrderItem {
  menuId: number;
  menuName: string;
  unitPrice: number;
  quantity: number;
  linePrice: number;
}

export interface Order {
  id: number;
  storeId: number;
  storeName: string;
  items: OrderItem[];
  totalPrice: number;
  /** 한 줄 주소 (도로명 + 상세) — 기존 주문도 항상 있음. 화면 표시는 이 값 */
  deliveryAddress: string;
  /** 나눈 주소 (#77) — V18 이전 주문은 null */
  zipCode: string | null;
  roadAddress: string | null;
  detailAddress: string | null;
  /** 배달 요청사항 (선택, V19) — 없으면 null */
  deliveryRequest: string | null;
  status: OrderStatus;
  createdAt: string;
  updatedAt: string;
  deliveredAt: string | null;
  /** 매장이 거절한 주문만 (V27) — 고객이 취소한 주문은 null */
  rejection: OrderRejection | null;
}

export interface OrderRejection {
  code: string;
  /** 거절 당시의 사유 이름 */
  reason: string;
  detail: string | null;
  rejectedAt: string;
}

/** 사장님이 고를 수 있는 거절 사유 (관리자가 공통코드에서 관리) */
export interface RejectReason {
  code: string;
  name: string;
  detailRequired: boolean;
}

export interface OrderPayment {
  id: number;
  amount: number;
  paymentMethod: 'CARD';
  status: PaymentStatus;
  paidAt: string;
  cancelledAt: string | null;
  refundedAt: string | null;
  /** 누적 환불액 (부분 환불 포함, V21) */
  refundedAmount: number;
}

export interface OrderDetail extends Order {
  payment: OrderPayment | null;
}

export interface Payment {
  id: number;
  orderId: number;
  amount: number;
  paymentMethod: 'CARD';
  orderStatus: OrderStatus;
  paidAt: string;
  status: PaymentStatus;
  cancelledAt: string | null;
  refundedAt: string | null;
  /** 누적 환불액 (부분 환불 포함, V21) */
  refundedAmount: number;
}

export interface Notification {
  id: number;
  eventType: string;
  orderId: number;
  message: string;
  createdAt: string;
  sendStatus: 'PENDING' | 'SENT' | 'FAILED' | 'SKIPPED';
  sentAt: string | null;
  read: boolean;
  readAt: string | null;
}

export interface Settlement {
  id: number;
  storeId: number;
  storeName: string;
  settlementDate: string;
  paymentCount: number;
  totalAmount: number;
  totalFee: number;
  salesSettlementAmount: number;
  refundCount: number;
  refundAmount: number;
  refundFee: number;
  refundSettlementAmount: number;
  carriedInAmount: number;
  carriedOutAmount: number;
  settlementAmount: number;
  status: SettlementStatus;
  aggregatedAt: string;
  confirmedAt: string | null;
  paidAt: string | null;
}

export interface AdminSettlement extends Settlement {
  confirmedBy: { id: number; username: string } | null;
  paidBy: { id: number; username: string } | null;
}

export interface OutboxEvent {
  id: number;
  eventId: string;
  eventType: string;
  aggregateType: string;
  aggregateId: number;
  status: OutboxStatus;
  attemptCount: number;
  lastError: string | null;
  nextAttemptAt: string | null;
  createdAt: string;
  publishedAt: string | null;
}

export type ReconciliationKind = 'TOSS' | 'SETTLEMENT';
export type MismatchStatus = 'OPEN' | 'RESOLVED' | 'CLOSED';
export type MismatchType =
  | 'PG_ONLY'
  | 'INTERNAL_ONLY'
  | 'AMOUNT_MISMATCH'
  | 'BALANCE_MISMATCH'
  | 'SETTLEMENT_MISSING'
  | 'SALES_MISMATCH'
  | 'REFUND_MISMATCH'
  | 'CARRYOVER_MISMATCH'
  | 'REFUND_NOT_DEDUCTED';

/** 대사 실행 1회 (V33, V34). compared*는 토스 금액 또는 정산에 적힌 금액 */
export interface ReconciliationRun {
  id: number;
  kind: ReconciliationKind;
  targetDate: string;
  status: 'COMPLETED' | 'FAILED';
  checkedCount: number;
  inProgressCount: number;
  mismatchCount: number;
  ignoredCount: number;
  internalApprovedAmount: number;
  internalCanceledAmount: number;
  comparedApprovedAmount: number;
  comparedCanceledAmount: number;
  error: string | null;
  startedAt: string;
  finishedAt: string;
}

export interface ReconciliationMismatch {
  id: number;
  kind: ReconciliationKind;
  type: MismatchType;
  status: MismatchStatus;
  /** 토스 결제 키 또는 "매장 id:날짜" */
  referenceKey: string;
  orderId: number | null;
  storeId: number | null;
  storeName: string | null;
  settlementDate: string | null;
  internalAmount: number | null;
  comparedAmount: number | null;
  detail: string | null;
  firstFoundDate: string;
  firstFoundAt: string;
  lastCheckedAt: string;
  resolvedAt: string | null;
  handledBy: string | null;
  handleNote: string | null;
}

/** 토스 승인 시도 (V32) — 관리자 화면은 자동으로 판단하지 못한 NEEDS_REVIEW만 조회 */
export interface PaymentAttempt {
  id: number;
  orderId: number;
  paymentKey: string;
  amount: number;
  status: 'REQUESTED' | 'UNKNOWN' | 'RECORDED' | 'REJECTED' | 'COMPENSATED' | 'NEEDS_REVIEW' | 'CLOSED';
  checkCount: number;
  lastError: string | null;
  requestedAt: string;
  handledBy: string | null;
  handledAt: string | null;
  handleNote: string | null;
}

export type OwnerApplicationStatus = 'REQUESTED' | 'APPROVED' | 'REJECTED';

/** 사장님 전환 신청 (V17 승인제) */
export interface OwnerApplication {
  id: number;
  userId: number;
  username: string;
  businessName: string;
  status: OwnerApplicationStatus;
  rejectReason: string | null;
  requestedAt: string;
  decidedAt: string | null;
  decidedBy: string | null;
}

export interface ApiErrorBody {
  status: number;
  error: string;
  code: string | null;
  message: string;
  path: string;
  traceId: string;
}

/** 사장님 실시간 주문 알림 (SSE `order` 이벤트, #76) — 토스트용. 목록은 API로 다시 받음 */
export interface OwnerOrderEvent {
  notificationId: number;
  /** 새 주문 / 고객 취소 (V31) / 배달 완료 후 관리자 환불 */
  type: 'PAYMENT_COMPLETED' | 'ORDER_CANCELLED' | 'PAYMENT_REFUNDED';
  orderId: number;
  storeId: number;
  amount: number;
  message: string;
  occurredAt: string;
}

/** 토스 결제 사용 여부 (V20) — 키가 없으면 enabled=false, 화면은 모의 결제 버튼 */
export interface TossConfig {
  enabled: boolean;
  clientKey: string | null;
  /** REAL: 토스 테스트 결제창 / FAKE: 토스에 접속하지 않는 가짜 결제창 (V21) */
  mode: 'REAL' | 'FAKE';
}

/** 결제창(requestPayment)에 그대로 넘길 값 — 금액·주문번호는 서버가 정함 */
export interface TossCheckout {
  clientKey: string;
  customerKey: string;
  tossOrderId: string;
  amount: number;
  orderName: string;
}

/** 공통코드 그룹·코드 (V26, backoffice) — version은 수정할 때 그대로 돌려보냄 (동시 수정이면 409) */
export interface CodeGroup {
  groupCode: string;
  name: string;
  description: string | null;
  version: number;
  updatedAt: string;
  codeCount: number;
}

export interface CommonCode {
  groupCode: string;
  code: string;
  name: string;
  sortOrder: number;
  enabled: boolean;
  version: number;
  updatedAt: string;
}

/** 주문·매출 통계 (backoffice) — 매출은 결제일, 환불은 환불일, 주문 상태는 주문일 기준 */
export interface DailySales {
  date: string;
  paymentCount: number;
  salesAmount: number;
  refundAmount: number;
  feeAmount: number;
}

export interface OrderStatusCount {
  status: OrderStatus;
  count: number;
}

export interface SalesStatistics {
  from: string;
  to: string;
  summary: {
    paymentCount: number;
    salesAmount: number;
    refundAmount: number;
    netSalesAmount: number;
    feeAmount: number;
  };
  daily: DailySales[];
  orderStatuses: OrderStatusCount[];
  topStores: { storeId: number; storeName: string; paymentCount: number; salesAmount: number }[];
}

/** 통합 검색 (backoffice) — 종류마다 10건까지. hasMore면 더 있음 */
export interface SearchSection<T> {
  items: T[];
  hasMore: boolean;
}

export interface SearchResult {
  members: SearchSection<{ id: number; username: string; role: Role; createdAt: string | null }>;
  stores: SearchSection<{ id: number; name: string; ownerUsername: string; createdAt: string | null }>;
  orders: SearchSection<{
    id: number;
    /** 체험 관리자에게는 데모 회원이 아니면 null */
    customerUsername: string | null;
    storeName: string;
    totalPrice: number;
    status: OrderStatus;
    paymentStatus: PaymentStatus | null;
    createdAt: string | null;
  }>;
}

/** 처리 이력 (backoffice) — targetId는 정산·신청 번호, 환불이면 주문 번호 */
export type HistoryType = 'SETTLEMENT' | 'OWNER_APPLICATION' | 'REFUND' | 'FEE_RATE';

export interface HistoryItem {
  type: HistoryType;
  action: 'PENDING' | 'CONFIRMED' | 'PAID' | 'APPROVED' | 'REJECTED' | 'REFUNDED' | 'FEE_RATE_CHANGED';
  targetId: number;
  subject: string;
  detail: string | null;
  amount: number | null;
  actor: string | null;
  processedAt: string;
}
