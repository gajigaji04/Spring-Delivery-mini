/** 서버가 전체 개수를 주지 않아 이전과 다음만 있다 */
export function Pager({ page, hasNext, onChange }: { page: number; hasNext: boolean; onChange: (p: number) => void }) {
  if (page === 0 && !hasNext) return null;
  return (
    <div className="row pager">
      <button type="button" className="btn btn--ghost" disabled={page === 0} onClick={() => onChange(page - 1)}>
        이전
      </button>
      <span className="muted num">{page + 1}</span>
      <button type="button" className="btn btn--ghost" disabled={!hasNext} onClick={() => onChange(page + 1)}>
        다음
      </button>
    </div>
  );
}
