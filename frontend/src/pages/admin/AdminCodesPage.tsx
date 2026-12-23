import { Fragment, useState, type FormEvent } from 'react';
import {
  CODE_MAX,
  CODE_NAME_MAX,
  codeError,
  nameError,
  nextSortOrder,
  sortOrderError,
} from '../../admin/commonCodes';
import { ApiError } from '../../api/client';
import { backofficeApi } from '../../api/endpoints';
import type { CommonCode } from '../../api/types';
import { useAuth } from '../../auth/AuthContext';
import { DelayedSpinner } from '../../components/DelayedSpinner';
import { ErrorMessage } from '../../components/ErrorMessage';
import { formatDateTime } from '../../components/format';
import { useAsync } from '../../hooks/useAsync';

type Draft = { code: string; name: string; sortOrder: string };

/** 공통코드 관리 (V26, 운영 관리 모듈 backoffice). 삭제는 없고 "사용 안 함"으로만 숨김 — 과거 기록이 코드를 참조하므로 */
export default function AdminCodesPage() {
  const { me } = useAuth();
  // 체험 관리자는 서버도 조회만 허용 (403 DEMO_ADMIN_SCOPE) → 누를 수 없는 버튼은 보이지 않게
  const canWrite = !me?.demoAccount;
  const groups = useAsync(() => backofficeApi.codeGroups(), []);
  const [selected, setSelected] = useState<string | null>(null);
  const groupCode = selected ?? groups.data?.[0]?.groupCode ?? null;
  const [addingGroup, setAddingGroup] = useState(false);

  return (
    <section>
      <h1>공통코드</h1>
      {!canWrite && <p className="notice">체험 관리자는 공통코드를 조회만 할 수 있습니다.</p>}
      <ErrorMessage error={groups.error} />
      {groups.loading && !groups.data && <DelayedSpinner />}
      {groups.data && (
        <div className="row">
          {groupCode && (
            <select aria-label="코드 그룹" value={groupCode} onChange={(e) => setSelected(e.target.value)}>
              {groups.data.map((g) => (
                <option key={g.groupCode} value={g.groupCode}>
                  {g.name} ({g.groupCode}) · {g.codeCount}개
                </option>
              ))}
            </select>
          )}
          {canWrite && !addingGroup && (
            <button type="button" className="btn btn--ghost" onClick={() => setAddingGroup(true)}>
              그룹 추가
            </button>
          )}
        </div>
      )}
      {addingGroup && (
        <GroupForm
          onCancel={() => setAddingGroup(false)}
          onCreated={(created) => {
            setAddingGroup(false);
            setSelected(created);
            groups.reload();
          }}
        />
      )}
      {/* key: 그룹을 바꾸면 이전 그룹에서 입력하던 값·목록을 버림 */}
      {groupCode && (
        <CodeTable
          key={groupCode}
          groupCode={groupCode}
          description={groups.data?.find((g) => g.groupCode === groupCode)?.description ?? null}
          canWrite={canWrite}
          onCountChanged={groups.reload}
        />
      )}
    </section>
  );
}

function GroupForm({ onCancel, onCreated }: { onCancel: () => void; onCreated: (groupCode: string) => void }) {
  const [groupCode, setGroupCode] = useState('');
  const [name, setName] = useState('');
  const [description, setDescription] = useState('');
  const [invalid, setInvalid] = useState<string | null>(null);
  const [error, setError] = useState<unknown>(null);
  const [busy, setBusy] = useState(false);

  const onSubmit = async (e: FormEvent) => {
    e.preventDefault();
    const problem = codeError(groupCode) ?? nameError(name);
    setInvalid(problem);
    setError(null);
    if (problem) return;
    setBusy(true);
    try {
      await backofficeApi.createCodeGroup({ groupCode, name: name.trim(), description: description.trim() || null });
      onCreated(groupCode);
    } catch (err) {
      setError(err);
      setBusy(false);
    }
  };

  return (
    <form className="form" onSubmit={(e) => void onSubmit(e)}>
      <label>
        그룹 코드 (만든 뒤에는 바꿀 수 없습니다)
        <input
          autoFocus
          value={groupCode}
          maxLength={CODE_MAX}
          placeholder="예: ORDER_REJECT_REASON"
          onChange={(e) => setGroupCode(e.target.value.toUpperCase())}
        />
      </label>
      <label>
        그룹 이름
        <input value={name} maxLength={CODE_NAME_MAX} onChange={(e) => setName(e.target.value)} />
      </label>
      <label>
        설명 (선택)
        <input value={description} maxLength={255} onChange={(e) => setDescription(e.target.value)} />
      </label>
      {invalid && <p className="muted" role="alert">{invalid}</p>}
      <ErrorMessage error={error} />
      <span className="row">
        <button type="submit" className="btn" disabled={busy}>
          {busy ? '저장 중…' : '그룹 저장'}
        </button>
        <button type="button" className="btn btn--ghost" disabled={busy} onClick={onCancel}>
          취소
        </button>
      </span>
    </form>
  );
}

interface CodeTableProps {
  groupCode: string;
  description: string | null;
  canWrite: boolean;
  onCountChanged: () => void;
}

function CodeTable({ groupCode, description, canWrite, onCountChanged }: CodeTableProps) {
  const { data, error, loading, reload } = useAsync(() => backofficeApi.codes(groupCode), [groupCode]);
  // 입력 중인 행 — 한 번에 하나만. target이 null이면 새 코드
  const [editing, setEditing] = useState<{ target: CommonCode | null; draft: Draft } | null>(null);
  const [invalid, setInvalid] = useState<string | null>(null);
  const [actionError, setActionError] = useState<unknown>(null);
  const [busy, setBusy] = useState(false);

  const open = (target: CommonCode | null) => {
    setInvalid(null);
    setActionError(null);
    setEditing({
      target,
      draft: target
        ? { code: target.code, name: target.name, sortOrder: String(target.sortOrder) }
        : { code: '', name: '', sortOrder: String(nextSortOrder(data ?? [])) },
    });
  };

  const act = async (action: () => Promise<unknown>) => {
    setBusy(true);
    setActionError(null);
    try {
      await action();
      setEditing(null);
      reload();
      return true;
    } catch (err) {
      setActionError(err);
      // 수정 충돌: 이전 version으로는 다시 눌러도 계속 실패함 → 입력을 닫고 최신 목록을 보여 줌
      // (새 코드의 409는 코드 중복이라 입력을 남겨 고칠 수 있게 함)
      if (err instanceof ApiError && err.status === 409 && editing?.target !== null) {
        setEditing(null);
        reload();
      }
      return false;
    } finally {
      setBusy(false);
    }
  };

  const onSubmit = async (e: FormEvent) => {
    e.preventDefault();
    if (!editing) return;
    const { target, draft } = editing;
    const problem = (target ? null : codeError(draft.code)) ?? nameError(draft.name) ?? sortOrderError(draft.sortOrder);
    setInvalid(problem);
    if (problem) return;
    const values = { name: draft.name.trim(), sortOrder: Number(draft.sortOrder) };
    if (target) {
      await act(() =>
        backofficeApi.updateCode(groupCode, target.code, { ...values, enabled: target.enabled, version: target.version }),
      );
    } else if (await act(() => backofficeApi.createCode(groupCode, { code: draft.code, ...values }))) {
      onCountChanged();
    }
  };

  const toggle = (c: CommonCode) =>
    act(() =>
      backofficeApi.updateCode(groupCode, c.code, {
        name: c.name,
        sortOrder: c.sortOrder,
        enabled: !c.enabled,
        version: c.version,
      }),
    );

  const form = editing && (
    <form className="form" style={{ marginTop: 12 }} onSubmit={(e) => void onSubmit(e)}>
      {!editing.target && (
        <label>
          코드 (만든 뒤에는 바꿀 수 없습니다)
          <input
            autoFocus
            value={editing.draft.code}
            maxLength={CODE_MAX}
            onChange={(e) => setEditing({ ...editing, draft: { ...editing.draft, code: e.target.value.toUpperCase() } })}
          />
        </label>
      )}
      <label>
        이름
        <input
          autoFocus={editing.target !== null}
          value={editing.draft.name}
          maxLength={CODE_NAME_MAX}
          onChange={(e) => setEditing({ ...editing, draft: { ...editing.draft, name: e.target.value } })}
        />
      </label>
      <label>
        정렬 순서 (작을수록 위)
        <input
          inputMode="numeric"
          value={editing.draft.sortOrder}
          onChange={(e) => setEditing({ ...editing, draft: { ...editing.draft, sortOrder: e.target.value } })}
        />
      </label>
      {invalid && <p className="muted" role="alert">{invalid}</p>}
      <ErrorMessage error={actionError} />
      <span className="row">
        <button type="submit" className="btn" disabled={busy}>
          {busy ? '저장 중…' : '저장'}
        </button>
        <button type="button" className="btn btn--ghost" disabled={busy} onClick={() => setEditing(null)}>
          취소
        </button>
      </span>
    </form>
  );

  return (
    <>
      {description && <p className="muted">{description}</p>}
      {/* 입력 중이면 오류는 폼 안에 — 표 아래에서 저장하면 위쪽 오류가 화면 밖이라 반응이 없어 보임 */}
      <ErrorMessage error={error ?? (editing ? null : actionError)} />
      {loading && !data && <DelayedSpinner />}
      {data && (
        <>
          <div className="table-wrap">
            <table>
              <thead>
                <tr>
                  <th>순서</th>
                  <th>코드</th>
                  <th>이름</th>
                  <th>상태</th>
                  <th>수정 시각</th>
                  {canWrite && <th>관리</th>}
                </tr>
              </thead>
              <tbody>
                {data.map((c) => (
                  <Fragment key={c.code}>
                    <tr>
                      <td className="num">{c.sortOrder}</td>
                      <td>{c.code}</td>
                      <td>{c.name}</td>
                      <td>
                        <span className={`badge ${c.enabled ? 'badge--ok' : ''}`}>
                          {c.enabled ? '사용' : '사용 안 함'}
                        </span>
                      </td>
                      <td>{formatDateTime(c.updatedAt)}</td>
                      {canWrite && (
                        <td>
                          <span className="row" style={{ flexWrap: 'nowrap', whiteSpace: 'nowrap' }}>
                            <button type="button" className="btn btn--ghost" disabled={busy} onClick={() => open(c)}>
                              수정
                            </button>
                            {/* 입력 중에는 막음 — 처리 후 목록을 다시 받으며 입력하던 값이 사라지지 않도록 */}
                            <button
                              type="button"
                              className="btn btn--ghost"
                              disabled={busy || editing !== null}
                              onClick={() => void toggle(c)}
                            >
                              {c.enabled ? '사용 중지' : '다시 사용'}
                            </button>
                          </span>
                        </td>
                      )}
                    </tr>
                    {editing?.target?.code === c.code && (
                      <tr>
                        <td colSpan={6}>{form}</td>
                      </tr>
                    )}
                  </Fragment>
                ))}
              </tbody>
            </table>
          </div>
          {data.length === 0 && <p className="notice">등록된 코드가 없습니다.</p>}
          {canWrite &&
            (editing && !editing.target ? (
              form
            ) : (
              <button type="button" className="btn" style={{ marginTop: 12 }} disabled={busy} onClick={() => open(null)}>
                코드 추가
              </button>
            ))}
        </>
      )}
    </>
  );
}
