import { useState } from 'react';
import { useNavigate, useParams } from 'react-router-dom';
import { orderApi, paymentApi, tossApi } from '../api/endpoints';
import { isStaleOrderState } from '../api/errorMessages';
import { useAuth } from '../auth/AuthContext';
import { DelayedSpinner } from '../components/DelayedSpinner';
import { ErrorMessage } from '../components/ErrorMessage';
import { formatDateTime, Money, orderLabel, paymentStatusLabel, rejectionText, StatusBadge } from '../components/format';
import { useAsync } from '../hooks/useAsync';
import { usePolling } from '../hooks/usePolling';
import { nextStep } from '../orders/orderFlow';
import { isAwaitingStoreUpdate, isCancellable, ORDER_POLL_MS } from '../orders/orderLive';
import { RejectOrderForm } from './owner/RejectOrderForm';
import { fakeTossCheckoutPath, openTossCardPayment } from '../payments/tossSdk';

// 결제 응답을 못 받은 채(타임아웃·새로고침) 다시 누르면 같은 키로 보내야 이중 결제가 안 됨
// → 주문별로 키를 sessionStorage에 두고, 결제가 끝나면 지움 (docs/api.md 멱등성 키)
function idempotencyKeyFor(orderId: number): string {
  const storageKey = `pay-key:${orderId}`;
  try {
    const saved = sessionStorage.getItem(storageKey);
    if (saved) return saved;
    const key = crypto.randomUUID();
    sessionStorage.setItem(storageKey, key);
    return key;
  } catch {
    return crypto.randomUUID();
  }
}

function forgetIdempotencyKey(orderId: number): void {
  try {
    sessionStorage.removeItem(`pay-key:${orderId}`);
  } catch {
    // 저장소를 못 쓰는 환경 — 지울 것도 없음
  }
}

export default function OrderDetailPage() {
  const orderId = Number(useParams().id);
  const { me } = useAuth();
  const navigate = useNavigate();
  const { data: order, error, loading, reload } = useAsync(() => orderApi.get(orderId), [orderId]);
  // 토스 결제 사용 여부 (V20) — 키가 없거나 조회에 실패하면 모의 결제 버튼
  const isCustomer = me?.role === 'CUSTOMER';
  const { data: tossConfig, error: tossConfigError } = useAsync(
    () => (isCustomer ? tossApi.config() : Promise.resolve(null)),
    [isCustomer],
  );
  const tossEnabled = tossConfig?.enabled === true;
  const mockPaymentEnabled = !tossEnabled && (tossConfig != null || tossConfigError != null);
  const [actionError, setActionError] = useState<unknown>(null);
  const [busy, setBusy] = useState(false);
  const [rejecting, setRejecting] = useState(false);

  // after: 성공했거나 주문 상태가 이미 바뀌어(409 이미 결제·취소됨) 다시 할 일이 없을 때 실행
  const run = async (action: () => Promise<unknown>, after?: () => void) => {
    setBusy(true);
    setActionError(null);
    try {
      await action();
      after?.();
      reload();
    } catch (err) {
      setActionError(err);
      // 다른 탭·기기에서 이미 결제·취소된 경우 — 버튼이 최신 상태와 맞도록 주문을 다시 불러옴 (#77)
      if (isStaleOrderState(err)) {
        after?.();
        reload();
      }
    } finally {
      setBusy(false);
    }
  };

  // 고객: 사장님이 처리하면 새로고침 없이 반영 (orders/orderLive — 결제완료부터 배달 중까지만 10초마다 다시 조회)
  //   → 수락된 주문에 취소 버튼이 남아 있는 시간을 줄임. 그 사이 눌러도 서버가 409로 막고 화면을 다시 불러옴(isStaleOrderState)
  usePolling(isCustomer && order != null && isAwaitingStoreUpdate(order.status) && !busy, ORDER_POLL_MS, reload);

  if (loading && !order) return <DelayedSpinner />;
  if (!order) return <ErrorMessage error={error} />;

  const isOwner = me?.role === 'OWNER';

  const step = nextStep(order.status); // 사장님의 다음 처리

  return (
    <section>
      <h1>
        주문 #{order.id} <StatusBadge label={orderLabel(order)} />
      </h1>
      <p>
        {order.storeName} · {order.zipCode && <span className="muted num">({order.zipCode}) </span>}
        {order.deliveryAddress}
      </p>
      {order.deliveryRequest && (
        <p className="order-req">
          <span className="muted">요청사항</span> {order.deliveryRequest}
        </p>
      )}
      {order.rejection && (
        <p className="notice">
          매장이 주문을 거절했습니다. 사유: {rejectionText(order.rejection)}
          {order.payment && isCustomer && ' (결제는 전액 취소되었습니다)'}
        </p>
      )}
      <div className="table-wrap">
        <table>
          <thead>
            <tr>
              <th>메뉴</th>
              <th className="amount">단가</th>
              <th className="amount">수량</th>
              <th className="amount">금액</th>
            </tr>
          </thead>
          <tbody>
            {order.items.map((i) => (
              <tr key={i.menuId}>
                <td>{i.menuName}</td>
                <td className="amount"><Money value={i.unitPrice} /></td>
                <td className="amount num">{i.quantity}</td>
                <td className="amount"><Money value={i.linePrice} /></td>
              </tr>
            ))}
          </tbody>
        </table>
      </div>
      <p>
        합계 <strong><Money value={order.totalPrice} /></strong>
      </p>
      <p className="muted">
        {/* 배달 전에는 '배달완료 -'가 완료된 것처럼 읽혀 시각이 있을 때만 표시 */}
        주문 {formatDateTime(order.createdAt)}
        {order.deliveredAt && <> · 배달완료 {formatDateTime(order.deliveredAt)}</>}
      </p>

      <h2>결제</h2>
      {order.payment ? (
        <p>
          <StatusBadge label={paymentStatusLabel[order.payment.status]} /> <Money value={order.payment.amount} /> ·{' '}
          {formatDateTime(order.payment.paidAt)}
          {order.payment.refundedAmount > 0 && (
            <>
              {' '}· 환불 <Money value={order.payment.refundedAmount} />
            </>
          )}
        </p>
      ) : (
        <p className="notice">결제 전입니다.</p>
      )}

      <ErrorMessage error={actionError} />
      <div className="row">
        {isCustomer && order.status === 'ORDER_REQUEST' && tossEnabled && (
          // 서버가 정한 금액·주문번호로 결제창을 엶 → 성공하면 /payments/toss/success로 이동해 서버 승인 (V20)
          <button
            type="button"
            className="btn"
            disabled={busy}
            onClick={() =>
              run(async () => {
                const checkout = await tossApi.checkout(order.id);
                // 가짜 PG 모드(V21)면 토스 SDK 대신 이 앱의 가짜 결제창으로
                if (tossConfig?.mode === 'FAKE') navigate(fakeTossCheckoutPath(checkout, order.id));
                else await openTossCardPayment(checkout, order.id);
              })
            }
          >
            {/* 가짜 PG 모드는 실제 토스 결제창이 아님 → '토스 결제창'으로 오해하지 않도록 '데모 결제 승인'으로 표시 */}
            {tossConfig?.mode === 'FAKE' ? '데모 결제 승인 (실제 결제 없음)' : '토스페이먼츠로 결제 (테스트)'}
          </button>
        )}
        {isCustomer && order.status === 'ORDER_REQUEST' && mockPaymentEnabled && (
          <button
            type="button"
            className="btn"
            disabled={busy}
            onClick={() => run(() => paymentApi.pay(order.id, idempotencyKeyFor(order.id)), () => forgetIdempotencyKey(order.id))}
          >
            카드 결제
          </button>
        )}
        {/* 취소는 주문수락 전까지만 (이후는 409, 배달완료 뒤에는 관리자 환불) */}
        {isCustomer && isCancellable(order.status) && (
          <button type="button" className="btn btn--danger" disabled={busy} onClick={() => run(() => orderApi.cancel(order.id))}>
            주문 취소
          </button>
        )}
        {isOwner && step && (
          <button type="button" className="btn" disabled={busy} onClick={() => run(() => orderApi.changeStatus(order.id, step.to))}>
            {step.action}
          </button>
        )}
        {isOwner && order.status === 'PAYMENT_COMPLETED' && !rejecting && (
          <button type="button" className="btn btn--danger" disabled={busy} onClick={() => setRejecting(true)}>
            거절
          </button>
        )}
      </div>
      {isOwner && order.status === 'PAYMENT_COMPLETED' && rejecting && (
        <RejectOrderForm
          order={order}
          busy={busy}
          onReject={(code, detail) => run(() => orderApi.reject(order.id, code, detail), () => setRejecting(false))}
          onClose={() => setRejecting(false)}
        />
      )}
    </section>
  );
}
