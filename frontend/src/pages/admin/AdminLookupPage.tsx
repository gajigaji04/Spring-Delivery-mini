import { useState, type FormEvent, type ReactNode } from 'react';
import { useSearchParams } from 'react-router-dom';
import {
  HISTORY_TYPES,
  historyLabel,
  historyTarget,
  missingActorLabel,
  keywordError,
  ROLE_LABEL,
  SEARCH_MAX,
} from '../../admin/lookup';
import { backofficeApi } from '../../api/endpoints';
import type { HistoryType, SearchSection } from '../../api/types';
import { useAuth } from '../../auth/AuthContext';
import { DelayedSpinner } from '../../components/DelayedSpinner';
import { ErrorMessage } from '../../components/ErrorMessage';
import {
  formatDateTime,
  Money,
  orderStatusLabel,
  orderStatusTone,
  paymentStatusLabel,
  StatusBadge,
  won,
} from '../../components/format';
import { Pager } from '../../components/Pager';
import { useAsync } from '../../hooks/useAsync';

/**
 * 통합 검색·처리 이력 (운영 관리 모듈 backoffice)
 * 탭과 검색어를 주소에 둠 → 결과에서 회원·매장을 눌러 이어 찾은 뒤 뒤로 가기로 돌아올 수 있음
 */
export default function AdminLookupPage() {
  const { me } = useAuth();
  const [params, setParams] = useSearchParams();
  const history = params.get('tab') === 'history';
  const keyword = params.get('q') ?? '';

  return (
    <section>
      <h1>조회</h1>
      {/* 범위는 서버가 정함 (DemoScope) */}
      {me?.demoAccount && (
        <p className="notice">체험 관리자는 데모 회원과 데모 매장만 볼 수 있습니다. 다른 회원의 아이디는 표시되지 않습니다.</p>
      )}
      <div className="row" style={{ marginBottom: 20 }}>
        <div className="seg" role="group" aria-label="조회 종류">
          <button type="button" className={history ? '' : 'on'} aria-pressed={!history} onClick={() => setParams({})}>
            통합 검색
          </button>
          <button
            type="button"
            className={history ? 'on' : ''}
            aria-pressed={history}
            onClick={() => setParams({ tab: 'history' })}
          >
            처리 이력
          </button>
        </div>
      </div>
      {history ? (
        <HistoryPanel />
      ) : (
        // key: 결과를 눌러 검색어가 바뀌면 입력 칸도 그 검색어로 다시 시작
        <SearchPanel key={keyword} keyword={keyword} onSearch={(q) => setParams({ q })} />
      )}
    </section>
  );
}

function SearchPanel({ keyword, onSearch }: { keyword: string; onSearch: (q: string) => void }) {
  const [input, setInput] = useState(keyword);
  const [invalid, setInvalid] = useState<string | null>(null);
  // 주소로 바로 들어온 잘못된 검색어는 서버에 보내지 않음
  const searchable = keyword !== '' && !keywordError(keyword);
  const { data, error, loading, reload } = useAsync(
    () => (searchable ? backofficeApi.search(keyword) : Promise.resolve(undefined)),
    [keyword],
  );

  const onSubmit = (e: FormEvent) => {
    e.preventDefault();
    const problem = keywordError(input);
    setInvalid(problem);
    if (problem) return;
    // 같은 검색어면 주소가 그대로라 다시 조회되지 않음 → 직접 새로 읽음
    if (input.trim() === keyword) reload();
    else onSearch(input.trim());
  };

  return (
    <div className="stats">
      <form className="row lookup-form" role="search" onSubmit={onSubmit}>
        <input
          type="search"
          aria-label="검색어"
          value={input}
          maxLength={SEARCH_MAX}
          placeholder="회원 아이디, 매장 이름, 주문번호"
          onChange={(e) => setInput(e.target.value)}
        />
        <button type="submit" className="btn" disabled={loading && searchable}>
          검색
        </button>
      </form>
      {invalid && <p className="muted" role="alert">{invalid}</p>}
      <ErrorMessage error={error} />
      {loading && searchable && <DelayedSpinner />}
      {data && !loading && !error && (
        <>
          <ResultSection title="회원" section={data.members} head={['아이디', '역할', '가입']}>
            {(m) => (
              <tr key={m.id}>
                <td>
                  <LinkButton onClick={() => onSearch(m.username)}>{m.username}</LinkButton>
                </td>
                <td>{ROLE_LABEL[m.role]}</td>
                <td>{formatDateTime(m.createdAt)}</td>
              </tr>
            )}
          </ResultSection>
          <ResultSection title="매장" section={data.stores} head={['매장', '사장님', '등록']}>
            {(s) => (
              <tr key={s.id}>
                <td>
                  <LinkButton onClick={() => onSearch(s.name)}>{s.name}</LinkButton>
                </td>
                <td>{s.ownerUsername}</td>
                <td>{formatDateTime(s.createdAt)}</td>
              </tr>
            )}
          </ResultSection>
          <ResultSection
            title="주문"
            section={data.orders}
            head={['번호', '매장', '주문한 회원', '금액', '주문 상태', '결제', '주문 시각']}
            note="주문은 주문번호, 회원 아이디, 매장 이름이 정확히 같을 때 최신순으로 나옵니다. 위에서 회원이나 매장을 누르면 그 주문을 볼 수 있습니다."
          >
            {(o) => (
              <tr key={o.id}>
                <td className="num">{o.id}</td>
                <td>{o.storeName}</td>
                <td>{o.customerUsername ?? <span className="muted">비공개</span>}</td>
                <td>
                  <Money value={o.totalPrice} />
                </td>
                <td>
                  <StatusBadge label={orderStatusLabel[o.status]} tone={orderStatusTone[o.status]} />
                </td>
                <td>{o.paymentStatus ? paymentStatusLabel[o.paymentStatus] : '-'}</td>
                <td>{formatDateTime(o.createdAt)}</td>
              </tr>
            )}
          </ResultSection>
        </>
      )}
    </div>
  );
}

function LinkButton({ onClick, children }: { onClick: () => void; children: ReactNode }) {
  return (
    <button type="button" className="lookup-link" onClick={onClick}>
      {children}
    </button>
  );
}

function ResultSection<T>({
  title,
  section,
  head,
  note,
  children,
}: {
  title: string;
  section: SearchSection<T>;
  head: string[];
  note?: string;
  children: (item: T) => ReactNode;
}) {
  return (
    <div className="lookup-section">
      <h2>{title}</h2>
      {section.items.length === 0 ? (
        <p className="muted">찾은 {title}이 없습니다.</p>
      ) : (
        <div className="table-wrap">
          <table>
            <thead>
              <tr>
                {head.map((h) => (
                  <th key={h}>{h}</th>
                ))}
              </tr>
            </thead>
            <tbody>{section.items.map(children)}</tbody>
          </table>
        </div>
      )}
      {section.hasMore && <p className="muted">처음 {section.items.length}건만 표시했습니다.</p>}
      {note && <p className="muted">{note}</p>}
    </div>
  );
}

function HistoryPanel() {
  const [type, setType] = useState<HistoryType | ''>('');
  const [page, setPage] = useState(0);
  const { data, error, loading } = useAsync(() => backofficeApi.histories(type, page), [type, page]);

  return (
    <div className="stats">
      <div className="row">
        <select
          aria-label="이력 종류"
          value={type}
          onChange={(e) => {
            setType(e.target.value as HistoryType | '');
            setPage(0);
          }}
        >
          {HISTORY_TYPES.map(([value, label]) => (
            <option key={value} value={value}>
              {label}
            </option>
          ))}
        </select>
      </div>
      <ErrorMessage error={error} />
      {loading && !data && <DelayedSpinner />}
      {data && !error && (
        <div className={loading ? 'stats--loading' : undefined} aria-busy={loading}>
          {data.items.length === 0 ? (
            <p className="notice">처리 이력이 없습니다.</p>
          ) : (
            <div className="table-wrap">
              <table>
                <thead>
                  <tr>
                    <th>처리 시각</th>
                    <th>처리</th>
                    <th>대상</th>
                    <th>내용</th>
                    <th>처리한 관리자</th>
                  </tr>
                </thead>
                <tbody>
                  {data.items.map((h, i) => (
                    <tr key={`${h.type}-${h.targetId}-${h.action}-${i}`}>
                      <td>{formatDateTime(h.processedAt)}</td>
                      <td>{historyLabel(h)}</td>
                      <td>{historyTarget(h)}</td>
                      <td>{[h.amount != null ? won(h.amount) : null, h.detail].filter(Boolean).join(' · ') || '-'}</td>
                      <td>
                        {/* V29 이전 환불은 처리자 기록이 없음. 그 밖의 null은 체험 관리자에게 가린 아이디 */}
                        {h.actor ?? <span className="muted">{missingActorLabel(h)}</span>}
                      </td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
          )}
          <Pager page={page} hasNext={data.hasNext} onChange={setPage} />
          <p className="muted">
            환불은 처리한 관리자가 저장되지 않습니다. 매일 자동으로 하는 정산 집계, 공통코드 수정, 매장 수수료율 변경은 이 목록에 나오지 않습니다.
          </p>
        </div>
      )}
    </div>
  );
}
