import { useState, type FormEvent } from 'react';
import { orderApi } from '../../api/endpoints';
import type { Order } from '../../api/types';
import { ErrorMessage } from '../../components/ErrorMessage';
import { won } from '../../components/format';
import { useAsync } from '../../hooks/useAsync';
import { REJECT_DETAIL_MAX, rejectError } from '../../owner/rejectOrder';

/** 주문 거절 입력 (사장님 주문 관리·주문 상세 공통) — 거절하면 되돌릴 수 없어 사유를 고른 뒤 한 번 더 누르게 함 */
export function RejectOrderForm({
  order,
  busy,
  onReject,
  onClose,
}: {
  order: Order;
  busy: boolean;
  onReject: (reasonCode: string, detail: string) => void;
  onClose: () => void;
}) {
  const { data: reasons, error } = useAsync(() => orderApi.rejectReasons(), []);
  const [code, setCode] = useState('');
  const [detail, setDetail] = useState('');
  const [invalid, setInvalid] = useState<string | null>(null);
  const reason = reasons?.find((r) => r.code === code);

  const onSubmit = (e: FormEvent) => {
    e.preventDefault();
    const problem = rejectError(reason, detail);
    setInvalid(problem);
    if (!problem) onReject(code, detail.trim());
  };

  return (
    <form className="form reject-form" onSubmit={onSubmit} aria-label={`주문 #${order.id} 거절`}>
      <ErrorMessage error={error} />
      {reasons?.length === 0 && <p className="muted">고를 수 있는 거절 사유가 없습니다. 관리자에게 문의해 주세요.</p>}
      <label>
        거절 사유
        <select autoFocus value={code} disabled={!reasons?.length} onChange={(e) => setCode(e.target.value)}>
          <option value="">사유 선택</option>
          {reasons?.map((r) => (
            <option key={r.code} value={r.code}>
              {r.name}
            </option>
          ))}
        </select>
      </label>
      <label>
        설명 {reason?.detailRequired ? '(필수)' : '(선택)'}
        <input
          value={detail}
          maxLength={REJECT_DETAIL_MAX}
          placeholder="예: 오늘 준비한 닭이 모두 떨어졌어요"
          onChange={(e) => setDetail(e.target.value)}
        />
      </label>
      {invalid && <p role="alert">{invalid}</p>}
      <p className="muted">사유와 설명은 고객에게 그대로 보입니다. 결제 {won(order.totalPrice)}은 전액 취소되고, 되돌릴 수 없습니다.</p>
      <span className="row">
        <button type="submit" className="btn btn--danger" disabled={busy || !reasons?.length}>
          {busy ? '거절 중…' : '거절하고 환불'}
        </button>
        <button type="button" className="btn btn--ghost" disabled={busy} onClick={onClose}>
          닫기
        </button>
      </span>
    </form>
  );
}
