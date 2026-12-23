import { useState, type FormEvent } from 'react';
import { menuApi, storeApi } from '../../api/endpoints';
import type { Store } from '../../api/types';
import { useAuth } from '../../auth/AuthContext';
import { DelayedSpinner } from '../../components/DelayedSpinner';
import { ErrorMessage } from '../../components/ErrorMessage';
import { PrefetchLink } from '../../components/PrefetchLink';
import { useAsync } from '../../hooks/useAsync';
import { useOwner } from '../../owner/OwnerContext';

export default function OwnerStoresPage() {
  const { me, reloadMe } = useAuth();
  const owner = useOwner();
  const storeIds = me?.storeIds ?? [];
  // 내 매장 id는 /me(DB 기준)에서 받음 → 매장 수만큼 단건 조회
  const { data: stores, error, loading, reload } = useAsync(
    () => Promise.all(storeIds.map((id) => storeApi.get(id))),
    [storeIds.join(',')],
  );
  const [name, setName] = useState('');
  const [formError, setFormError] = useState<unknown>(null);

  const onCreate = async (e: FormEvent) => {
    e.preventDefault();
    setFormError(null);
    try {
      await storeApi.create(name);
      setName('');
      await reloadMe(); // storeIds 갱신
    } catch (err) {
      setFormError(err);
    }
  };

  // 매장 전환 버튼의 이름(OwnerContext)도 함께 새로 받음
  const onSaved = () => {
    reload();
    void owner.reload();
  };

  return (
    <section>
      <h1>내 매장</h1>
      <ErrorMessage error={error} />
      {loading && <DelayedSpinner />}
      {stores?.length === 0 && <p className="notice">매장이 없습니다.</p>}
      <ul className="list">
        {stores?.map((s) => <StoreCard key={s.id} store={s} onSaved={onSaved} />)}
      </ul>

      <h2>매장 추가</h2>
      <form className="form" onSubmit={onCreate}>
        <label>
          매장 이름
          <input value={name} onChange={(e) => setName(e.target.value)} maxLength={50} required />
        </label>
        <ErrorMessage error={formError} />
        <button className="btn">추가</button>
      </form>
    </section>
  );
}

function StoreCard({ store, onSaved }: { store: Store; onSaved: () => void }) {
  const [editing, setEditing] = useState(false);
  const [menuName, setMenuName] = useState('');
  const [price, setPrice] = useState('');
  const [error, setError] = useState<unknown>(null);
  const [message, setMessage] = useState<string | null>(null);

  const onAddMenu = async (e: FormEvent) => {
    e.preventDefault();
    setError(null);
    setMessage(null);
    try {
      const menu = await menuApi.create({ storeId: store.id, name: menuName, price: Number(price) });
      setMenuName('');
      setPrice('');
      setMessage(`${menu.name} 등록됨`);
    } catch (err) {
      setError(err);
    }
  };

  return (
    <li className="card">
      <PrefetchLink to={`/stores/${store.id}`} page="storeDetail">
        <strong>{store.name}</strong>
      </PrefetchLink>{' '}
      <span className="muted">#{store.id}</span>{' '}
      {!editing && (
        <button type="button" className="link" onClick={() => setEditing(true)}>
          정보 수정
        </button>
      )}
      {editing ? (
        <StoreInfoForm
          store={store}
          onCancel={() => setEditing(false)}
          onSaved={() => {
            setEditing(false);
            setMessage('가게 정보를 저장했어요');
            onSaved();
          }}
        />
      ) : (
        <p className={store.description ? 'store-intro' : 'store-intro muted'}>
          {store.description ?? '가게 소개가 없어요. 고객 매장 화면에 보여 줄 소개를 적어 보세요.'}
        </p>
      )}
      <form className="row" onSubmit={onAddMenu} style={{ marginTop: 'var(--space-2)' }}>
        <input placeholder="메뉴 이름" value={menuName} onChange={(e) => setMenuName(e.target.value)} maxLength={50} required />
        <input
          placeholder="가격(원)"
          type="number"
          min={1}
          step={1}
          inputMode="numeric"
          value={price}
          onChange={(e) => setPrice(e.target.value)}
          required
        />
        <button className="btn btn--ghost">메뉴 등록</button>
      </form>
      {message && <p className="muted">{message}</p>}
      <ErrorMessage error={error} />
    </li>
  );
}

function StoreInfoForm({ store, onCancel, onSaved }: { store: Store; onCancel: () => void; onSaved: () => void }) {
  const [name, setName] = useState(store.name);
  const [description, setDescription] = useState(store.description ?? '');
  const [saving, setSaving] = useState(false);
  const [error, setError] = useState<unknown>(null);

  const onSubmit = async (e: FormEvent) => {
    e.preventDefault();
    setSaving(true);
    setError(null);
    try {
      await storeApi.update(store.id, { name, description });
      onSaved();
    } catch (err) {
      setError(err);
      setSaving(false);
    }
  };

  return (
    <form className="form" onSubmit={onSubmit} style={{ margin: 'var(--s-3) 0 var(--s-5)' }}>
      <label>
        매장 이름
        <input value={name} onChange={(e) => setName(e.target.value)} maxLength={50} required autoFocus />
      </label>
      <label>
        가게 소개 (선택, {description.length}/255)
        <textarea value={description} onChange={(e) => setDescription(e.target.value)} maxLength={255} rows={3} />
      </label>
      <p className="muted">바꾼 이름은 지난 주문과 정산 화면에도 보여요.</p>
      <ErrorMessage error={error} />
      <div className="row">
        <button className="btn" disabled={saving}>
          저장
        </button>
        <button type="button" className="btn btn--ghost" disabled={saving} onClick={onCancel}>
          취소
        </button>
      </div>
    </form>
  );
}
