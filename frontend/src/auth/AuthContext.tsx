import { createContext, useCallback, useContext, useEffect, useMemo, useState, type ReactNode } from 'react';
import { refreshAccessToken } from '../api/client';
import { authApi } from '../api/endpoints';
import type { MyInfo } from '../api/types';
import { tokenStore } from './tokenStore';

type AuthStatus = 'loading' | 'anonymous' | 'authenticated';

interface AuthContextValue {
  status: AuthStatus;
  me: MyInfo | null;
  /** 역할에 맞는 화면으로 이동할 수 있도록 /me 결과를 돌려준다 */
  login: (username: string, password: string) => Promise<MyInfo>;
  /** 데모 배포에서만 쓴다 */
  demoAdminLogin: () => Promise<MyInfo>;
  logout: () => Promise<void>;
  reloadMe: () => Promise<unknown>;
}

const AuthContext = createContext<AuthContextValue | null>(null);

export function AuthProvider({ children }: { children: ReactNode }) {
  const [status, setStatus] = useState<AuthStatus>('loading');
  const [me, setMe] = useState<MyInfo | null>(null);

  const loadMe = useCallback(async () => {
    // 발급한 뒤 역할이 바뀌었을 수 있어 토큰이 아니라 /me로 판단한다
    const info = await authApi.me();
    setMe(info);
    setStatus('authenticated');
    return info;
  }, []);

  useEffect(() => {
    // 새로고침하면 메모리의 토큰이 사라지므로 시작할 때 재발급으로 로그인을 복구한다.
    // StrictMode에서 effect가 두 번 돌아도 재발급은 한 번만 한다
    let cancelled = false;
    refreshAccessToken()
      .then(async (ok) => {
        if (ok) await loadMe();
        else setStatus('anonymous');
      })
      .catch(() => {
        if (!cancelled) setStatus('anonymous');
      });
    const unsubscribe = tokenStore.subscribe((token) => {
      if (token === null) {
        setMe(null);
        setStatus('anonymous');
      }
    });
    return () => {
      cancelled = true;
      unsubscribe();
    };
  }, [loadMe]);

  const login = useCallback(
    async (username: string, password: string) => {
      const { accessToken } = await authApi.login(username, password);
      tokenStore.set(accessToken);
      return loadMe();
    },
    [loadMe],
  );

  const demoAdminLogin = useCallback(async () => {
    const { accessToken } = await authApi.demoAdminLogin();
    tokenStore.set(accessToken);
    return loadMe();
  }, [loadMe]);

  const logout = useCallback(async () => {
    try {
      await authApi.logout();
    } finally {
      // 서버는 만료될 때까지 Access Token을 받아 주므로 여기서 반드시 지운다
      tokenStore.clear();
    }
  }, []);

  const value = useMemo(
    () => ({ status, me, login, demoAdminLogin, logout, reloadMe: loadMe }),
    [status, me, login, demoAdminLogin, logout, loadMe],
  );
  return <AuthContext.Provider value={value}>{children}</AuthContext.Provider>;
}

export function useAuth(): AuthContextValue {
  const ctx = useContext(AuthContext);
  if (!ctx) throw new Error('AuthProvider 밖에서 useAuth를 사용했습니다');
  return ctx;
}
