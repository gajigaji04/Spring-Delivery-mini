// 기준은 docs/api.md. 시각은 시간대 표시가 없는 Asia/Seoul 문자열이다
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
  /** 없으면 null */
  email: string | null;
  /** false면 소셜로만 가입한 회원이라 현재 비밀번호 없이 설정한다 */
  hasPassword: boolean;
  /** 공개 데모 계정은 비밀번호와 이메일을 바꿀 수 없다 */
  demoAccount: boolean;
  /** false면 비밀번호 찾기에 쓸 수 없다 */
  emailVerified: boolean;
  /** 인증을 기다리는 주소. 없으면 null */
  pendingEmail: string | null;
}

export interface Store {
  id: number;
  name: string;
  /** 없으면 null */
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
  /** 도로명과 상세 주소를 합친 한 줄. 화면에는 이 값을 보여 준다 */
  deliveryAddress: string;
  /** V18 이전 주문은 null */
  zipCode: string | null;
  roadAddress: string | null;
  detailAddress: string | null;
  /** 없으면 null */
  deliveryRequest: string | null;
  status: OrderStatus;
  createdAt: string;
  updatedAt: string;
  deliveredAt: string | null;
  /** 고객이 취소한 주문은 null */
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

/** 고객 정보는 서버가 주지 않는다 */
export interface AdminPayment {
  id: number;
  orderId: number;
  storeId: number;
  storeName: string;
  orderStatus: OrderStatus;
  status: PaymentStatus;
  amount: number;
  refundedAmount: number;
  /** 배달 전이거나 이미 끝난 결제면 0 */
  refundableAmount: number;
  /** 토스를 거친 결제인지. 환불하면 토스 취소가 이어진다 */
  gatewayPayment: boolean;
  paidAt: string;
}

export interface PaymentRefund {
  refundId: number;
  paymentId: number;
  amount: number;
  paymentStatus: PaymentStatus;
  refundedAmount: number;
  refundableAmount: number;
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

/** compared로 시작하는 값은 토스 금액, 정산 대사는 정산에 적힌 금액 */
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

/** 관리자 화면에서는 자동으로 판단하지 못한 NEEDS_REVIEW만 조회한다 */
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

/** 사장님 전환 신청 */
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

/** 토스트에만 쓰고 목록은 API로 다시 받는다 */
export interface OwnerOrderEvent {
  notificationId: number;
  /** 새 주문, 고객 취소, 배달완료 후 관리자 환불 */
  type: 'PAYMENT_COMPLETED' | 'ORDER_CANCELLED' | 'PAYMENT_REFUNDED';
  orderId: number;
  storeId: number;
  amount: number;
  message: string;
  occurredAt: string;
}

/** 키가 없으면 enabled가 false이고 화면은 모의 결제를 보여 준다 */
export interface TossConfig {
  enabled: boolean;
  clientKey: string | null;
  /** FAKE면 토스에 접속하지 않는 가짜 결제창을 쓴다 */
  mode: 'REAL' | 'FAKE';
}

/** 결제창에 그대로 넘기는 값. 금액과 주문번호는 서버가 정한다 */
export interface TossCheckout {
  clientKey: string;
  customerKey: string;
  tossOrderId: string;
  amount: number;
  orderName: string;
}

/** version은 수정할 때 그대로 돌려보낸다. 그 사이 다른 관리자가 고쳤으면 409 */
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

/** 매출은 결제일, 환불은 환불일, 주문 상태는 주문일 기준 */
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

/** 종류마다 10건까지. 더 있으면 hasMore가 true */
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

/** targetId는 정산이나 신청 번호. 환불이면 주문 번호 */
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
