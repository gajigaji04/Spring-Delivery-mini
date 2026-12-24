import { createContext, useCallback, useContext, useEffect, useMemo, useRef, useState, type ReactNode } from 'react';
import { orderApi, storeApi } from '../api/endpoints';
import { isStaleOrderState } from '../api/errorMessages';
import type { Order, OwnerOrderEvent, Store } from '../api/types';
import { useAuth } from '../auth/AuthContext';
import { useToast } from '../components/Toast';
import type { StreamStatus } from './orderStreamController';
import { nextStep } from '../orders/orderFlow';
import { effectiveStoreId, ordersOfStore } from './derive';
import { orderEventToast } from './orderEventToast';
import { disableSound, enableSound, playNewOrderSound, soundSupported } from './sound';
import { useOrderStream } from './useOrderStream';

/* 헤더, 홈, 주문 화면이 같은 매장과 주문을 쓰므로 한 곳에서 받는다 */

// 끝까지 받아야 하므로 상한을 두고, 넘으면 화면에 알린다
const PAGE_SIZE = 100;
const MAX_PAGES = 50;
const STORE_KEY = 'owner:selectedStoreId';
// 알림이 짧은 간격으로 여러 건 와도 목록은 한 번만 다시 받는다
const REFRESH_COALESCE_MS = 400;

interface OwnerValue {
  stores: Store[];
  store: Store | null;
  selectStore: (id: number) => void;
  /** 선택 매장의 주문, 최신순 */
  orders: Order[];
  loading: boolean;
  error: unknown;
  truncated: boolean;
  loadedAt: Date | null;
  /** 실패하면 error로 화면에 표시한다 */
  reload: () => Promise<boolean>;
  busyId: number | null;
  /** orders/orderFlow의 다음 단계로 바꾼다 */
  advance: (order: Order) => Promise<void>;
  /** 이미 다른 상태로 바뀌었어도 true를 돌려줘 입력을 닫게 한다 */
  rejectOrder: (order: Order, reasonCode: string, detail: string) => Promise<boolean>;
  waitCount: number;
  /** 사장님이 아니면 null */
  streamStatus: StreamStatus | null;
  soundOn: boolean;
  /** 클릭 핸들러에서만 호출 (브라우저 자동 재생 정책) */
  toggleSound: () => Promise<void>;
  soundAvailable: boolean;
}

const OwnerContext = createContext<OwnerValue | null>(null);

function readSavedStore(): number | null {
  try {
    const v = localStorage.getItem(STORE_KEY);
    return v ? Number(v) : null;
  } catch {
    return null;
  }
}

function saveStore(id: number): void {
  try {
    localStorage.setItem(STORE_KEY, String(id));
  } catch {
    // 저장하지 못하면 다음에 첫 매장으로 시작할 뿐이다
  }
}

async function fetchStoreOrders(storeId: number | null): Promise<{ orders: Order[]; truncated: boolean }> {
  const all: Order[] = [];
  if (storeId == null) return { orders: all, truncated: false };
  for (let page = 0; page < MAX_PAGES; page++) {
    const result = await storeApi.orders(storeId, page, PAGE_SIZE);
    all.push(...result.items);
    if (!result.hasNext) return { orders: all, truncated: false };
  }
  return { orders: all, truncated: true };
}

export function OwnerProvider({ children }: { children: ReactNode }) {
  const { me } = useAuth();
  const { notify, notifyError } = useToast();
  const isOwner = me?.role === 'OWNER';
  const storeKey = isOwner ? me.storeIds.join(',') : '';

  const [stores, setStores] = useState<Store[]>([]);
  const [selectedId, setSelectedId] = useState<number | null>(readSavedStore);
  const [allOrders, setAllOrders] = useState<Order[]>([]);
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState<unknown>(null);
  const [truncated, setTruncated] = useState(false);
  const [loadedAt, setLoadedAt] = useState<Date | null>(null);
  const [busyId, setBusyId] = useState<number | null>(null);
  const latest = useRef(0);
  const myStoreIds = useMemo(() => (storeKey ? storeKey.split(',').map(Number) : []), [storeKey]);
  // 매장을 바꾸면 그 매장 주문을 다시 받음 (reload가 이 값에 의존)
  const targetStoreId = effectiveStoreId(myStoreIds, selectedId);

  const reload = useCallback(async () => {
    if (!isOwner) return false;
    // 늦게 도착한 이전 요청이 최신 결과를 덮지 않도록 요청 번호로 구분
    const seq = ++latest.current;
    setLoading(true);
    setError(null);
    try {
      const [storeList, result] = await Promise.all([
        Promise.all(myStoreIds.map((id) => storeApi.get(id))),
        fetchStoreOrders(targetStoreId),
      ]);
      if (seq !== latest.current) return false;
      setStores(storeList);
      setAllOrders(result.orders);
      setTruncated(result.truncated);
      setLoadedAt(new Date());
      return true;
    } catch (e) {
      if (seq === latest.current) setError(e);
      return false;
    } finally {
      if (seq === latest.current) setLoading(false);
    }
  }, [isOwner, myStoreIds, targetStoreId]);

  useEffect(() => {
    if (!isOwner) {
      setStores([]);
      setAllOrders([]);
      return;
    }
    void reload();
  }, [isOwner, reload]);

  // 이벤트는 목록을 다시 받을 때라는 신호와 토스트 문구로만 쓰고, 화면은 항상 목록 API의 결과를 보여 준다
  const refreshTimer = useRef<ReturnType<typeof setTimeout>>(undefined);
  const scheduleRefresh = useCallback(() => {
    clearTimeout(refreshTimer.current);
    refreshTimer.current = setTimeout(() => void reload(), REFRESH_COALESCE_MS);
  }, [reload]);
  useEffect(() => () => clearTimeout(refreshTimer.current), []);

  const storesRef = useRef(stores);
  storesRef.current = stores;
  const onStreamEvent = useCallback(
    (e: OwnerOrderEvent) => {
      scheduleRefresh();
      notify(orderEventToast(e, storesRef.current.find((s) => s.id === e.storeId)?.name));
      if (e.type === 'PAYMENT_COMPLETED') playNewOrderSound();
    },
    [scheduleRefresh, notify],
  );
  const streamStatus = useOrderStream(isOwner ? me.id : null, { onEvent: onStreamEvent, onRefresh: scheduleRefresh });

  const [soundOn, setSoundOn] = useState(false);
  const toggleSound = useCallback(async () => {
    if (soundOn) {
      disableSound();
      setSoundOn(false);
      return;
    }
    const ok = await enableSound();
    setSoundOn(ok);
    notify(ok ? '새 주문이 오면 소리로 알려 드려요' : '브라우저가 소리를 막았어요. 사이트 소리 설정을 확인해 주세요', ok ? 'ok' : 'error');
  }, [soundOn, notify]);
  const soundAvailable = useMemo(soundSupported, []);

  // 매장 이름과 주문 목록이 어긋나지 않도록 같은 기준으로 고른다
  const store = stores.find((s) => s.id === targetStoreId) ?? null;

  const selectStore = useCallback(
    (id: number) => {
      setSelectedId(id);
      saveStore(id);
      const picked = stores.find((s) => s.id === id);
      if (picked) notify(`${picked.name}(으)로 전환했어요`);
    },
    [stores, notify],
  );

  const orders = useMemo(() => ordersOfStore(allOrders, store?.id ?? null), [allOrders, store]);

  const advance = useCallback(
    async (order: Order) => {
      const next = nextStep(order.status);
      if (busyId !== null || !next) return;
      setBusyId(order.id);
      try {
        await orderApi.changeStatus(order.id, next.to);
        // 응답 본문이 없어 화면의 상태만 바꾼다. 다음에 새로 받을 때 서버 값으로 맞춰진다
        setAllOrders((list) => list.map((o) => (o.id === order.id ? { ...o, status: next.to } : o)));
        notify(`${next.done} · #${order.id}`);
      } catch (e) {
        notifyError(e);
        // 다른 기기에서 먼저 처리했거나 고객이 취소했다
        if (isStaleOrderState(e)) await reload();
      } finally {
        setBusyId(null);
      }
    },
    [busyId, notify, notifyError, reload],
  );

  const rejectOrder = useCallback(
    async (order: Order, reasonCode: string, detail: string) => {
      if (busyId !== null) return false;
      setBusyId(order.id);
      try {
        await orderApi.reject(order.id, reasonCode, detail);
        notify(`주문을 거절하고 결제를 취소했어요 · #${order.id}`);
        // 저장된 사유 이름은 서버가 정하므로 목록을 다시 받는다
        await reload();
        return true;
      } catch (e) {
        notifyError(e);
        // 그 사이 고객이 취소했거나 다른 화면에서 수락했다
        if (!isStaleOrderState(e)) return false;
        await reload();
        return true;
      } finally {
        setBusyId(null);
      }
    },
    [busyId, notify, notifyError, reload],
  );

  const waitCount = useMemo(() => orders.filter((o) => o.status === 'PAYMENT_COMPLETED').length, [orders]);

  const value = useMemo(
    () => ({
      stores,
      store,
      selectStore,
      orders,
      loading,
      error,
      truncated,
      loadedAt,
      reload,
      busyId,
      advance,
      rejectOrder,
      waitCount,
      streamStatus,
      soundOn,
      toggleSound,
      soundAvailable,
    }),
    [
      stores,
      store,
      selectStore,
      orders,
      loading,
      error,
      truncated,
      loadedAt,
      reload,
      busyId,
      advance,
      rejectOrder,
      waitCount,
      streamStatus,
      soundOn,
      toggleSound,
      soundAvailable,
    ],
  );
  return <OwnerContext.Provider value={value}>{children}</OwnerContext.Provider>;
}

export function useOwner(): OwnerValue {
  const ctx = useContext(OwnerContext);
  if (!ctx) throw new Error('OwnerProvider 밖에서 useOwner를 사용했습니다');
  return ctx;
}
