import { useState } from 'react';
import { bestDay, niceMax, periodRange, shortWon, STAT_PERIODS, statusRows } from '../../admin/statistics';
import { backofficeApi } from '../../api/endpoints';
import type { DailySales } from '../../api/types';
import { useAuth } from '../../auth/AuthContext';
import { DelayedSpinner } from '../../components/DelayedSpinner';
import { ErrorMessage } from '../../components/ErrorMessage';
import { Money, orderStatusLabel, orderStatusTone, StatusBadge, won } from '../../components/format';
import { useAsync } from '../../hooks/useAsync';
import { seoulDate, shortDate } from '../../owner/derive';

/** 주문·매출 통계 (운영 관리 모듈 backoffice) — 매출은 결제일, 환불은 환불일 기준이라 배달완료일 기준인 정산과 다를 수 있음 */
export default function AdminStatisticsPage() {
  const { me } = useAuth();
  const [days, setDays] = useState<(typeof STAT_PERIODS)[number]>(30);
  const { data, error, loading, reload } = useAsync(() => {
    const { from, to } = periodRange(seoulDate(new Date()), days);
    return backofficeApi.sales(from, to);
  }, [days]);

  return (
    <section>
      <h1>주문·매출 통계</h1>
      {/* 체험 관리자는 서버가 데모 사장님 매장만 집계함 (DemoScope) */}
      {me?.demoAccount && <p className="notice">체험 관리자는 데모 매장의 통계만 볼 수 있습니다.</p>}
      <div className="row" style={{ marginBottom: 20 }}>
        <div className="seg" role="group" aria-label="조회 기간">
          {STAT_PERIODS.map((p) => (
            <button key={p} type="button" className={days === p ? 'on' : ''} aria-pressed={days === p} onClick={() => setDays(p)}>
              {p}일
            </button>
          ))}
        </div>
        <button type="button" className="btn btn--ghost" disabled={loading} onClick={reload}>
          새로 고침
        </button>
        {data && (
          <span className="muted num">
            {data.from} ~ {data.to} (오늘 포함)
          </span>
        )}
      </div>
      <ErrorMessage error={error} />
      {loading && !data && <DelayedSpinner />}
      {/* 조회에 실패하면 이전 기간의 숫자를 남기지 않음 — 고른 기간의 값으로 오해하지 않도록 */}
      {data && !error && (
        <div className={`stats${loading ? ' stats--loading' : ''}`} aria-busy={loading}>
          <div className="stat-tiles">
            <Tile label="매출" value={won(data.summary.salesAmount)} note="취소된 결제 제외" />
            <Tile label="환불" value={won(data.summary.refundAmount)} note="환불한 날 기준" />
            <Tile label="순매출" value={won(data.summary.netSalesAmount)} note="매출 − 환불" />
            <Tile label="플랫폼 수수료" value={won(data.summary.feeAmount)} note="환불된 수수료 제외" />
            <Tile
              label="결제 건수"
              value={`${data.summary.paymentCount.toLocaleString('ko-KR')}건`}
              note={
                data.summary.paymentCount
                  ? `평균 ${won(data.summary.salesAmount / data.summary.paymentCount)}`
                  : '결제 없음'
              }
            />
          </div>

          {/* key: 기간이 바뀌면 고른 날짜를 버림 */}
          <SalesChart key={data.from} daily={data.daily} />

          <div className="stat-cols">
            <div>
              <h2>주문 상태</h2>
              <div className="table-wrap">
                <table>
                  <thead>
                    <tr>
                      <th>지금 상태</th>
                      <th className="r">주문</th>
                      <th className="r">비율</th>
                    </tr>
                  </thead>
                  <tbody>
                    {statusRows(data.orderStatuses).map((r) => (
                      <tr key={r.status}>
                        <td>
                          <StatusBadge label={orderStatusLabel[r.status]} tone={orderStatusTone[r.status]} />
                        </td>
                        <td className="r num">{r.count.toLocaleString('ko-KR')}</td>
                        <td className="r num">{r.percent}%</td>
                      </tr>
                    ))}
                  </tbody>
                </table>
              </div>
              <p className="muted">이 기간에 들어온 주문 기준이며, 결제하지 않은 주문도 포함합니다.</p>
            </div>
            <div>
              <h2>매장별 매출 상위 10곳</h2>
              {data.topStores.length === 0 ? (
                <p className="notice">이 기간에 매출이 없습니다.</p>
              ) : (
                <div className="table-wrap">
                  <table>
                    <thead>
                      <tr>
                        <th>매장</th>
                        <th className="r">결제</th>
                        <th className="r">매출</th>
                      </tr>
                    </thead>
                    <tbody>
                      {data.topStores.map((s) => (
                        <tr key={s.storeId}>
                          <td>{s.storeName}</td>
                          <td className="r num">{s.paymentCount.toLocaleString('ko-KR')}</td>
                          <td className="r">
                            <Money value={s.salesAmount} />
                          </td>
                        </tr>
                      ))}
                    </tbody>
                  </table>
                </div>
              )}
            </div>
          </div>
          <p className="muted">매출은 결제한 날 기준입니다. 정산은 배달을 마친 날 기준이라 같은 날짜라도 금액이 다를 수 있습니다.</p>
        </div>
      )}
    </section>
  );
}

function Tile({ label, value, note }: { label: string; value: string; note: string }) {
  return (
    <div className="surface stat-tile">
      <span>{label}</span>
      <b className="num">{value}</b>
      <small>{note}</small>
    </div>
  );
}

function SalesChart({ daily }: { daily: DailySales[] }) {
  const [picked, setPicked] = useState<string | null>(null);
  const best = bestDay(daily);
  const max = niceMax(best?.salesAmount ?? 0);
  const shown = daily.find((d) => d.date === picked) ?? best;

  return (
    <div className="surface chart-card">
      <div className="chart-card__head">
        <b>일별 매출</b>
      </div>
      {/* 짚은 날의 값. 짚지 않았으면 매출이 가장 큰 날 */}
      <p className="num">
        {shown ? (
          <>
            {shortDate(shown.date)}
            {shown.date === best?.date && ' (최고)'} · <b>{won(shown.salesAmount)}</b> · {shown.paymentCount}건
            {shown.refundAmount > 0 && ` · 환불 ${won(shown.refundAmount)}`}
          </>
        ) : (
          '이 기간에 매출이 없습니다.'
        )}
      </p>
      {best && (
        <>
          <div className="stat-chart" role="img" aria-label="일별 매출 막대 차트. 날짜별 값은 아래 표에 있습니다.">
            {[1, 0.5, 0].map((ratio) => (
              <div key={ratio} className="stat-chart__line" style={{ bottom: `${ratio * 100}%` }}>
                <span className="num">{shortWon(max * ratio)}</span>
              </div>
            ))}
            <div className="stat-chart__bars" onMouseLeave={() => setPicked(null)}>
              {daily.map((d) => (
                <div
                  key={d.date}
                  className={`stat-chart__day${picked === d.date ? ' stat-chart__day--on' : ''}`}
                  onMouseEnter={() => setPicked(d.date)}
                  onClick={() => setPicked(d.date)}
                >
                  <i style={{ height: `${(d.salesAmount / max) * 100}%` }} />
                </div>
              ))}
            </div>
          </div>
          <div className="stat-chart__foot num">
            <span>{shortDate(daily[0].date)}</span>
            <span>오늘 (진행 중)</span>
          </div>
        </>
      )}
      <details className="stat-details" style={{ marginTop: 20 }}>
        <summary>날짜별 표 보기</summary>
        <div className="table-wrap">
          <table>
            <thead>
              <tr>
                <th>날짜</th>
                <th className="r">결제</th>
                <th className="r">매출</th>
                <th className="r">환불</th>
                <th className="r">순매출</th>
              </tr>
            </thead>
            <tbody>
              {[...daily].reverse().map((d) => (
                <tr key={d.date}>
                  <td className="num">{d.date}</td>
                  <td className="r num">{d.paymentCount}</td>
                  <td className="r"><Money value={d.salesAmount} /></td>
                  <td className="r"><Money value={d.refundAmount} /></td>
                  <td className="r"><Money value={d.salesAmount - d.refundAmount} /></td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      </details>
    </div>
  );
}
