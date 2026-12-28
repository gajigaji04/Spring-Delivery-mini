import { Fragment, useState, type FormEvent, type ReactNode } from 'react';
import { useSearchParams } from 'react-router-dom';
import { KIND_LABEL, MISMATCH, NOTE_MAX, noteError } from '../../admin/reconciliation';
import { adminApi } from '../../api/endpoints';
import type { MismatchStatus, ReconciliationKind, ReconciliationRun } from '../../api/types';
import { useAuth } from '../../auth/AuthContext';
import { DelayedSpinner } from '../../components/DelayedSpinner';
import { ErrorMessage } from '../../components/ErrorMessage';
import { formatDateTime, StatusBadge, won } from '../../components/format';
import { Pager } from '../../components/Pager';
import { useAsync } from '../../hooks/useAsync';
import { addDays, seoulDate } from '../../owner/derive';

const TABS = [
  { key: 'mismatches', label: '불일치' },
  { key: 'attempts', label: '확인 필요 결제' },
  { key: 'runs', label: '실행 기록' },
] as const;

/** 결제와 정산 금액은 바꾸지 않고 확인한 결과만 남긴다 */
export default function AdminReconciliationPage() {
  const { me } = useAuth();
  const [params, setParams] = useSearchParams();
  const tab = TABS.find((t) => t.key === params.get('tab'))?.key ?? 'mismatches';

  if (me?.demoAccount) {
    return (
      <section>
        <h1>대사</h1>
        <p className="notice">대사 결과에는 다른 방문자의 결제가 함께 들어 있어 체험 관리자에게는 열지 않습니다.</p>
      </section>
    );
  }
  return (
    <section>
      <h1>대사</h1>
      <div className="row" style={{ marginBottom: 20 }}>
        <div className="seg" role="group" aria-label="대사 화면 종류">
          {TABS.map((t) => (
            <button
              key={t.key}
              type="button"
              className={tab === t.key ? 'on' : ''}
              aria-pressed={tab === t.key}
              onClick={() => setParams(t.key === 'mismatches' ? {} : { tab: t.key })}
            >
              {t.label}
            </button>
          ))}
        </div>
      </div>
      {tab === 'mismatches' && <MismatchPanel />}
      {tab === 'attempts' && <AttemptPanel />}
      {tab === 'runs' && <RunPanel />}
    </section>
  );
}

/** 요청하는 동안 같은 줄의 버튼을 막는다 */
function useAction() {
  const [busyId, setBusyId] = useState<number | null>(null);
  const [error, setError] = useState<unknown>(null);
  const act = async (id: number, action: () => Promise<unknown>) => {
    setBusyId(id);
    setError(null);
    try {
      await action();
      return true;
    } catch (e) {
      setError(e);
      return false;
    } finally {
      setBusyId(null);
    }
  };
  return { busyId, error, act };
}

/** 표의 행 아래에 펼치는 처리 내용 입력 */
function CloseForm({ colSpan, guide, busy, onSubmit, onCancel }: {
  colSpan: number;
  guide: ReactNode;
  busy: boolean;
  onSubmit: (note: string) => void;
  onCancel: () => void;
}) {
  const [note, setNote] = useState('');
  const [invalid, setInvalid] = useState<string | null>(null);
  const submit = (e: FormEvent) => {
    e.preventDefault();
    const problem = noteError(note);
    setInvalid(problem);
    if (!problem) onSubmit(note.trim());
  };
  return (
    <tr>
      <td colSpan={colSpan}>
        <form className="form" onSubmit={submit}>
          <p className="muted">{guide}</p>
          <label>
            처리 내용
            <input autoFocus value={note} maxLength={NOTE_MAX} onChange={(e) => setNote(e.target.value)} />
          </label>
          {invalid && <p className="muted" role="alert">{invalid}</p>}
          <span className="row">
            <button type="submit" className="btn" disabled={busy}>{busy ? '저장 중…' : '처리 완료'}</button>
            <button type="button" className="btn btn--ghost" disabled={busy} onClick={onCancel}>취소</button>
          </span>
        </form>
      </td>
    </tr>
  );
}

function MismatchPanel() {
  const [status, setStatus] = useState<MismatchStatus>('OPEN');
  const [page, setPage] = useState(0);
  const { data, error, loading, reload } = useAsync(() => adminApi.mismatches(status, page), [status, page]);
  const { busyId, error: actionError, act } = useAction();
  const [closing, setClosing] = useState<number | null>(null);

  const close = async (id: number, note: string) => {
    if (await act(id, () => adminApi.closeMismatch(id, note))) {
      setClosing(null);
      reload();
    }
  };

  return (
    <>
      <select
        aria-label="불일치 상태"
        style={{ marginBottom: 16 }}
        value={status}
        onChange={(e) => {
          setStatus(e.target.value as MismatchStatus);
          setPage(0);
          setClosing(null);
        }}
      >
        <option value="OPEN">확인 필요</option>
        <option value="RESOLVED">자동 해결</option>
        <option value="CLOSED">처리 완료</option>
      </select>
      <ErrorMessage error={error ?? actionError} />
      {loading && <DelayedSpinner />}
      {data && data.items.length > 0 && (
        <div className="table-wrap card-table">
          <table>
            <thead>
              <tr>
                <th>종류</th>
                <th>대상</th>
                <th className="amount">내부 결제 기준</th>
                <th className="amount">토스 · 정산 기록</th>
                <th>발견</th>
                <th>처리</th>
              </tr>
            </thead>
            <tbody>
              {data.items.map((m) => (
                <Fragment key={m.id}>
                  <tr>
                    <td className="card-table__text">
                      <strong>{MISMATCH[m.type].label}</strong>
                      <br />
                      <span className="muted">{MISMATCH[m.type].hint}</span>
                    </td>
                    <td className="card-table__text">
                      {m.kind === 'SETTLEMENT' ? (
                        <>
                          {m.storeName ?? `매장 #${m.storeId}`} · {m.settlementDate}
                        </>
                      ) : (
                        <>
                          {m.orderId ? `주문 #${m.orderId}` : '주문 모름'}
                          <br />
                          <span className="muted">{m.referenceKey}</span>
                        </>
                      )}
                      {m.detail && (
                        <>
                          <br />
                          <span className="muted">{m.detail}</span>
                        </>
                      )}
                    </td>
                    <td className="amount num" data-label="내부 결제 기준">{m.internalAmount === null ? '없음' : won(m.internalAmount)}</td>
                    <td className="amount num" data-label="토스 · 정산 기록">{m.comparedAmount === null ? '없음' : won(m.comparedAmount)}</td>
                    <td data-label="발견">{formatDateTime(m.firstFoundAt)}</td>
                    <td className={m.status === 'OPEN' ? 'card-table__action' : 'card-table__text'}>
                      {m.status === 'OPEN' ? (
                        <button type="button" className="btn btn--ghost" disabled={closing === m.id} onClick={() => setClosing(m.id)}>
                          닫기
                        </button>
                      ) : (
                        <span className="muted">
                          {m.handledBy ? `${m.handledBy} · ` : ''}
                          {formatDateTime(m.resolvedAt)}
                          {m.handleNote && ` · ${m.handleNote}`}
                        </span>
                      )}
                    </td>
                  </tr>
                  {closing === m.id && (
                    <CloseForm
                      colSpan={6}
                      busy={busyId === m.id}
                      guide="결제·정산 금액은 바뀌지 않습니다. 원인을 고쳤다면 다음 대사에서 자동으로 해결되니, 기록을 고칠 수 없을 때만 닫아 주세요."
                      onSubmit={(note) => void close(m.id, note)}
                      onCancel={() => setClosing(null)}
                    />
                  )}
                </Fragment>
              ))}
            </tbody>
          </table>
        </div>
      )}
      {data?.items.length === 0 && <p className="notice">{status === 'OPEN' ? '확인할 불일치가 없습니다.' : '기록이 없습니다.'}</p>}
      {data && <Pager page={page} hasNext={data.hasNext} onChange={setPage} />}
    </>
  );
}

function AttemptPanel() {
  const [page, setPage] = useState(0);
  const { data, error, loading, reload } = useAsync(() => adminApi.reviewAttempts(page), [page]);
  const { busyId, error: actionError, act } = useAction();
  const [closing, setClosing] = useState<number | null>(null);
  const [requested, setRequested] = useState<number | null>(null);

  const recheck = async (id: number, orderId: number) => {
    if (await act(id, () => adminApi.recheckAttempt(id))) {
      setRequested(orderId);
      reload();
    }
  };
  const close = async (id: number, note: string) => {
    if (await act(id, () => adminApi.closeAttempt(id, note))) {
      setClosing(null);
      reload();
    }
  };

  return (
    <>
      <p className="muted">
        토스 승인 결과를 서버가 판단하지 못한 결제입니다. 다시 확인했을 때 승인된 결제면 주문에 기록하고, 기록할 수 없거나 너무 늦었으면 고객에게 자동으로 취소됩니다.
      </p>
      {requested !== null && (
        <p className="notice" role="status">주문 #{requested} 결제를 다시 확인합니다. 결론이 나지 않으면 이 목록에 다시 나타납니다.</p>
      )}
      <ErrorMessage error={error ?? actionError} />
      {loading && <DelayedSpinner />}
      {data && data.items.length > 0 && (
        <div className="table-wrap card-table">
          <table>
            <thead>
              <tr>
                <th>주문</th>
                <th className="amount">금액</th>
                <th>원인</th>
                <th>요청</th>
                <th>처리</th>
              </tr>
            </thead>
            <tbody>
              {data.items.map((a) => (
                <Fragment key={a.id}>
                  <tr>
                    <td className="card-table__text">
                      #{a.orderId}
                      <br />
                      <span className="muted">{a.paymentKey}</span>
                    </td>
                    <td className="amount num" data-label="금액">{won(a.amount)}</td>
                    <td className="card-table__text" data-label="원인">{a.lastError ?? '-'}</td>
                    <td data-label="요청">{formatDateTime(a.requestedAt)}</td>
                    <td className="card-table__action">
                      <span className="row">
                        <button type="button" className="btn" disabled={busyId === a.id} onClick={() => void recheck(a.id, a.orderId)}>
                          다시 확인
                        </button>
                        <button
                          type="button"
                          className="btn btn--ghost"
                          disabled={busyId === a.id || closing === a.id}
                          onClick={() => setClosing(a.id)}
                        >
                          닫기
                        </button>
                      </span>
                    </td>
                  </tr>
                  {closing === a.id && (
                    <CloseForm
                      colSpan={5}
                      busy={busyId === a.id}
                      guide="토스 관리자 화면에서 직접 처리한 뒤 닫아 주세요. 토스에 돈이 남아 있으면 토스 대사에서 다시 발견됩니다."
                      onSubmit={(note) => void close(a.id, note)}
                      onCancel={() => setClosing(null)}
                    />
                  )}
                </Fragment>
              ))}
            </tbody>
          </table>
        </div>
      )}
      {data?.items.length === 0 && <p className="notice">확인할 결제가 없습니다.</p>}
      {data && <Pager page={page} hasNext={data.hasNext} onChange={setPage} />}
    </>
  );
}

function RunPanel() {
  const yesterday = addDays(seoulDate(new Date()), -1);
  const [kind, setKind] = useState<ReconciliationKind>('SETTLEMENT');
  const [date, setDate] = useState(yesterday);
  const [page, setPage] = useState(0);
  const { data, error, loading, reload } = useAsync(() => adminApi.reconciliationRuns(page), [page]);
  const { busyId, error: actionError, act } = useAction();

  const run = async (e: FormEvent) => {
    e.preventDefault();
    if (await act(0, () => adminApi.runReconciliation(kind, date))) {
      if (page === 0) reload();
      else setPage(0);
    }
  };

  return (
    <>
      <form className="row" onSubmit={(e) => void run(e)} style={{ marginBottom: 20 }}>
        <select aria-label="대사 종류" value={kind} onChange={(e) => setKind(e.target.value as ReconciliationKind)}>
          <option value="SETTLEMENT">{KIND_LABEL.SETTLEMENT}</option>
          <option value="TOSS">{KIND_LABEL.TOSS}</option>
        </select>
        <input aria-label="대사 날짜" type="date" required max={yesterday} value={date} onChange={(e) => setDate(e.target.value)} />
        <button type="submit" className="btn" disabled={busyId !== null}>{busyId !== null ? '대사 중…' : '대사 실행'}</button>
      </form>
      <ErrorMessage error={error ?? actionError} />
      {loading && <DelayedSpinner />}
      {data && data.items.length > 0 && (
        <div className="table-wrap">
          <table>
            <thead>
              <tr>
                <th>종류 · 날짜</th>
                <th>결과</th>
                <th className="amount">결제 (내부 / 비교)</th>
                <th className="amount">취소·환불 (내부 / 비교)</th>
                <th>실행</th>
              </tr>
            </thead>
            <tbody>
              {data.items.map((r) => (
                <tr key={r.id}>
                  <td>{KIND_LABEL[r.kind]} · {r.targetDate}</td>
                  <td><RunResult run={r} /></td>
                  <td className="amount num">
                    {r.status === 'FAILED' ? '-' : `${won(r.internalApprovedAmount)} / ${won(r.comparedApprovedAmount)}`}
                  </td>
                  <td className="amount num">
                    {r.status === 'FAILED' ? '-' : `${won(r.internalCanceledAmount)} / ${won(r.comparedCanceledAmount)}`}
                  </td>
                  <td>{formatDateTime(r.finishedAt)}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      )}
      {data?.items.length === 0 && <p className="notice">실행 기록이 없습니다.</p>}
      {data && <Pager page={page} hasNext={data.hasNext} onChange={setPage} />}
    </>
  );
}

function RunResult({ run }: { run: ReconciliationRun }) {
  if (run.status === 'FAILED') {
    return (
      <>
        <StatusBadge label="실패" tone="danger" />
        <br />
        <span className="muted">{run.error}</span>
      </>
    );
  }
  return (
    <>
      {run.mismatchCount > 0 ? <StatusBadge label={`불일치 ${run.mismatchCount}건`} tone="danger" /> : <StatusBadge label="일치" tone="ok" />}
      <br />
      <span className="muted">
        {run.kind === 'TOSS' ? `결제 ${run.checkedCount}건` : `매장 ${run.checkedCount}곳`} 확인
        {run.inProgressCount > 0 && ` · 진행 중 ${run.inProgressCount}건`}
      </span>
    </>
  );
}
