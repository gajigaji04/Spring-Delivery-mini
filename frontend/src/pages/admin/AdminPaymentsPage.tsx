import { Fragment, useState, type FormEvent } from 'react';
import { createRefundKeys, notRefundableReason, REASON_MAX, refundAmountError } from '../../admin/refund';
import { adminApi } from '../../api/endpoints';
import type { AdminPayment, PaymentStatus } from '../../api/types';
import { useAuth } from '../../auth/AuthContext';
import { DelayedSpinner } from '../../components/DelayedSpinner';
import { ErrorMessage } from '../../components/ErrorMessage';
import { formatDateTime, orderStatusLabel, paymentStatusLabel, StatusBadge, won, type Tone } from '../../components/format';
import { Pager } from '../../components/Pager';
import { useToast } from '../../components/Toast';
import { useAsync } from '../../hooks/useAsync';

const STATUS_TONE: Record<PaymentStatus, Tone> = {
  COMPLETED: 'ok',
  PARTIALLY_REFUNDED: 'warn',
  REFUNDED: 'neutral',
  CANCELLED: 'neutral',
};

export default function AdminPaymentsPage() {
  const { me } = useAuth();
  const { notify } = useToast();
  const [status, setStatus] = useState<PaymentStatus | ''>('');
  const [page, setPage] = useState(0);
  const { data, error, loading, reload } = useAsync(() => adminApi.payments(status || undefined, page), [status, page]);
  const [openId, setOpenId] = useState<number | null>(null);
  const [busy, setBusy] = useState(false);
  const [refundError, setRefundError] = useState<unknown>(null);
  // 폼을 닫았다 다시 열어도 같은 환불이면 같은 키를 쓰도록 화면이 들고 있는다
  const [keys] = useState(createRefundKeys);

  const toggle = (id: number | null) => {
    setOpenId(id);
    setRefundError(null);
  };

  const refund = async (send: () => Promise<number>) => {
    setBusy(true);
    setRefundError(null);
    try {
      const amount = await send();
      notify(`${won(amount)} 환불했습니다`);
      setOpenId(null);
    } catch (e) {
      setRefundError(e);
    } finally {
      setBusy(false);
      // 실패해도 서버에서는 처리됐을 수 있어 남은 금액을 다시 읽는다
      reload();
    }
  };

  const refundPart = (payment: AdminPayment, amount: number, reason: string) =>
    refund(async () => {
      const done = await adminApi.refundPart(payment.id, amount, reason, keys.keyFor(payment.id, amount, reason));
      keys.forget(payment.id, amount, reason);
      return done.amount;
    });

  const refundAll = (payment: AdminPayment) =>
    refund(async () => {
      const done = await adminApi.refundAll(payment.id);
      return done.amount - payment.refundedAmount;
    });

  return (
    <section>
      <h1>결제 관리</h1>
      {me?.demoAccount && <p className="muted">체험 관리자는 데모 매장의 결제만 보고 환불할 수 있습니다.</p>}
      <select
        aria-label="결제 상태"
        style={{ marginBottom: 16 }}
        value={status}
        onChange={(e) => {
          setStatus(e.target.value as PaymentStatus | '');
          setPage(0);
          toggle(null);
        }}
      >
        <option value="">전체</option>
        {(Object.keys(paymentStatusLabel) as PaymentStatus[]).map((s) => (
          <option key={s} value={s}>{paymentStatusLabel[s]}</option>
        ))}
      </select>
      <ErrorMessage error={error} />
      {loading && !data && <DelayedSpinner />}
      {data && data.items.length === 0 && <p className="notice">조건에 맞는 결제가 없습니다.</p>}
      {data && data.items.length > 0 && (
        <div className="table-wrap card-table">
          <table>
            <thead>
              <tr>
                <th>결제</th>
                <th>매장</th>
                <th>상태</th>
                <th className="amount">결제 금액</th>
                <th className="amount">환불한 금액</th>
                <th className="amount">환불 가능</th>
                <th>환불</th>
              </tr>
            </thead>
            <tbody>
              {data.items.map((p) => (
                <Fragment key={p.id}>
                  <tr>
                    <td>
                      <strong className="num">#{p.id}</strong> <span className="muted">주문 #{p.orderId}</span>
                      <br />
                      <span className="muted">{formatDateTime(p.paidAt)}</span>
                    </td>
                    <td>{p.storeName}</td>
                    <td>
                      <StatusBadge label={paymentStatusLabel[p.status]} tone={STATUS_TONE[p.status]} />
                      <br />
                      <span className="muted">{orderStatusLabel[p.orderStatus]}</span>
                    </td>
                    <td className="amount num" data-label="결제 금액">{won(p.amount)}</td>
                    <td className="amount num" data-label="환불한 금액">{won(p.refundedAmount)}</td>
                    <td className="amount num" data-label="환불 가능">{won(p.refundableAmount)}</td>
                    <td className="card-table__action">
                      {notRefundableReason(p) ? (
                        <span className="muted">{notRefundableReason(p)}</span>
                      ) : (
                        <button
                          type="button"
                          className="btn btn--ghost"
                          disabled={busy}
                          aria-expanded={openId === p.id}
                          aria-label={`결제 #${p.id} 환불`}
                          onClick={() => toggle(openId === p.id ? null : p.id)}
                        >
                          환불
                        </button>
                      )}
                    </td>
                  </tr>
                  {openId === p.id && (
                    <tr>
                      <td colSpan={7}>
                        {/* 처리된 결제는 폼이 사라지므로 오류는 폼 밖에서 보여 준다 */}
                        <ErrorMessage error={refundError} />
                        {notRefundableReason(p) === null && (
                          <RefundForm
                            payment={p}
                            busy={busy}
                            onPart={(amount, reason) => refundPart(p, amount, reason)}
                            onAll={() => refundAll(p)}
                            onCancel={() => toggle(null)}
                          />
                        )}
                      </td>
                    </tr>
                  )}
                </Fragment>
              ))}
            </tbody>
          </table>
        </div>
      )}
      {data && (
        <Pager
          page={page}
          hasNext={data.hasNext}
          onChange={(next) => {
            setPage(next);
            toggle(null);
          }}
        />
      )}
    </section>
  );
}

/** 환불은 되돌릴 수 없어 확정 버튼에 금액을 적는다 */
function RefundForm({ payment, busy, onPart, onAll, onCancel }: {
  payment: AdminPayment;
  busy: boolean;
  onPart: (amount: number, reason: string) => void;
  onAll: () => void;
  onCancel: () => void;
}) {
  const [mode, setMode] = useState<'part' | 'all'>('part');
  const [amount, setAmount] = useState('');
  const [reason, setReason] = useState('');
  const [invalid, setInvalid] = useState<string | null>(null);

  const submit = (e: FormEvent) => {
    e.preventDefault();
    if (mode === 'all') {
      onAll();
      return;
    }
    const problem = refundAmountError(amount, payment.refundableAmount);
    setInvalid(problem);
    if (!problem) onPart(Number(amount.trim()), reason.trim());
  };
  const partLabel =
    refundAmountError(amount, payment.refundableAmount) === null ? `${won(Number(amount.trim()))} 환불하기` : '환불하기';

  return (
    <form className="form" onSubmit={submit} noValidate>
      <div className="seg" role="group" aria-label="환불 방법">
        <button type="button" className={mode === 'part' ? 'on' : ''} aria-pressed={mode === 'part'} onClick={() => setMode('part')}>
          부분 환불
        </button>
        <button type="button" className={mode === 'all' ? 'on' : ''} aria-pressed={mode === 'all'} onClick={() => setMode('all')}>
          전액 환불
        </button>
      </div>
      {mode === 'part' ? (
        <>
          <label>
            환불 금액 (최대 {won(payment.refundableAmount)})
            <input autoFocus inputMode="numeric" value={amount} onChange={(e) => setAmount(e.target.value)} />
          </label>
          <label>
            사유 (선택)
            <input value={reason} maxLength={REASON_MAX} onChange={(e) => setReason(e.target.value)} />
          </label>
        </>
      ) : (
        <p>남은 금액 전부({won(payment.refundableAmount)})를 환불합니다.</p>
      )}
      <p className="muted">
        되돌릴 수 없습니다. 환불한 금액은 다음 정산에서 빠집니다.
        {payment.gatewayPayment && ' 토스에도 같은 금액의 취소를 요청합니다.'}
      </p>
      {invalid && <p className="muted" role="alert">{invalid}</p>}
      <span className="row">
        <button type="submit" className="btn" disabled={busy}>
          {busy ? '환불 중…' : mode === 'all' ? `${won(payment.refundableAmount)} 전액 환불하기` : partLabel}
        </button>
        <button type="button" className="btn btn--ghost" disabled={busy} onClick={onCancel}>취소</button>
      </span>
    </form>
  );
}
