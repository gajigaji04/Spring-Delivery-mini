import { tokenStore } from '../auth/tokenStore';
import { createServerWake, isGatewayFailure } from './serverWake';
import type { ApiErrorBody, TokenResponse } from './types';

// 빈 값이면 같은 출처로 호출한다. 그래야 배포에서 Refresh 쿠키가 다른 사이트의 쿠키로 취급되지 않는다
const BASE_URL: string = import.meta.env.VITE_API_BASE_URL ?? 'http://localhost:8090';
// 프록시가 SSE를 끊거나 모아 보내면 이 주소로 직접 연결한다. 쿠키 없이 Bearer만 쓰므로 다른 출처여도 된다
export const STREAM_BASE_URL: string = import.meta.env.VITE_STREAM_BASE_URL || BASE_URL;

export class ApiError extends Error {
  readonly status: number;
  readonly code: string | null;
  readonly traceId: string | null;

  constructor(status: number, message: string, code: string | null, traceId: string | null) {
    super(message);
    this.name = 'ApiError';
    this.status = status;
    this.code = code;
    this.traceId = traceId;
  }
}

export interface RequestOptions {
  method?: 'GET' | 'POST' | 'PUT' | 'PATCH' | 'DELETE';
  body?: unknown;
  query?: Record<string, string | number | undefined | null>;
  headers?: Record<string, string>;
  /** false면 Authorization 헤더를 붙이지 않고 401 재발급도 하지 않음 (로그인·가입 등) */
  auth?: boolean;
  /** Refresh 쿠키가 필요한 로그인, 재발급, 로그아웃 등에서만 true */
  withCredentials?: boolean;
  /** backoffice는 같은 출처로 보내므로 빈 값을 준다 */
  baseUrl?: string;
}

export interface ApiResponse<T> {
  data: T;
  headers: Headers;
}

/** 본문은 배열이고 페이지 정보는 헤더로 온다 */
export interface PageResult<T> {
  items: T[];
  hasNext: boolean;
  nextAfterId: number | null;
}

export function buildUrl(path: string, query?: RequestOptions['query'], base: string = BASE_URL): string {
  // 상대 주소(같은 출처)도 처리하도록 현재 페이지 주소를 기준으로 둠 (테스트 등 location이 없으면 절대 주소만)
  const url = new URL(base + path, globalThis.location?.origin);
  if (query) {
    for (const [k, v] of Object.entries(query)) {
      // 빈 문자열을 보내면 서버에서 400이 난다
      if (v !== undefined && v !== null && v !== '') url.searchParams.set(k, String(v));
    }
  }
  return url.toString();
}

export async function toApiError(res: Response): Promise<ApiError> {
  let body: Partial<ApiErrorBody> = {};
  try {
    body = await res.json();
  } catch {
    // CORS 거부처럼 공통 오류 형식이 아닌 응답은 상태 코드로만 처리한다
  }
  return new ApiError(
    res.status,
    body.message ?? `요청에 실패했습니다 (${res.status})`,
    body.code ?? null,
    body.traceId ?? res.headers.get('X-Trace-Id'),
  );
}

// 무료 호스팅의 절전 대응 (serverWake.ts).
// 서버가 응답하면 4xx여도 깨어 있는 것이다. 이 API는 503을 내지 않으므로 503은 플랫폼의 응답으로 본다
export const serverWake = createServerWake({
  probe: async () => {
    const res = await fetch(buildUrl('/api/users/social/providers'));
    return !isGatewayFailure(res.status) && res.status !== 503;
  },
});

// 같은 Refresh Token으로 두 번 재발급하면 서버가 탈취로 보고 로그인을 폐기한다.
// 탭 안에서는 진행 중인 Promise를 함께 쓰고, 탭 사이에서는 Web Locks로 순서를 맞춘다
let refreshing: Promise<boolean> | null = null;

async function doRefresh(): Promise<boolean> {
  // 서버가 깨는 중에 보낸 요청이 늦게 도착하면 재사용으로 보일 수 있다. 그래서 깨어난 뒤에 보내고 다시 시도하지 않는다
  await serverWake.whenSettled();
  const res = await fetch(buildUrl('/api/users/refresh'), { method: 'POST', credentials: 'include' });
  if (!res.ok) {
    tokenStore.clear();
    return false;
  }
  const body = (await res.json()) as TokenResponse;
  tokenStore.set(body.accessToken);
  return true;
}

export function refreshAccessToken(): Promise<boolean> {
  if (!refreshing) {
    const locks = typeof navigator !== 'undefined' ? navigator.locks : undefined;
    // lib.dom 타입은 콜백의 Promise를 한 겹 더 감싸므로 then으로 푼다
    const run = locks ? locks.request('delivery-mini:refresh', doRefresh).then((ok) => ok) : doRefresh();
    refreshing = run.finally(() => {
      refreshing = null;
    });
  }
  return refreshing;
}

export async function request<T>(
  path: string,
  options: RequestOptions = {},
  retried = false,
  wakeRetried = false,
): Promise<ApiResponse<T>> {
  const { method = 'GET', body, query, headers = {}, auth = true, withCredentials = false } = options;
  const finalHeaders: Record<string, string> = { ...headers };
  if (body !== undefined) finalHeaders['Content-Type'] = 'application/json';
  const token = tokenStore.get();
  if (auth && token) finalHeaders['Authorization'] = `Bearer ${token}`;

  // 서버가 깨는 중이면 기다렸다가 보낸다
  await serverWake.whenSettled();

  // 서버가 깨어나면 GET만 한 번 다시 보낸다. 결제 같은 요청은 서버에 도착했는지 알 수 없어 다시 보내지 않는다
  const retryAfterWake = async (failure: unknown): Promise<ApiResponse<T>> => {
    const awake = await serverWake.ensureAwake();
    if (awake && method === 'GET' && !wakeRetried) return request<T>(path, options, retried, true);
    throw failure;
  };

  let res: Response;
  try {
    res = await fetch(buildUrl(path, query, options.baseUrl), {
      method,
      headers: finalHeaders,
      body: body !== undefined ? JSON.stringify(body) : undefined,
      credentials: withCredentials ? 'include' : 'same-origin',
    });
  } catch (e) {
    return retryAfterWake(e);
  }
  if (isGatewayFailure(res.status)) {
    return retryAfterWake(await toApiError(res));
  }

  if (!res.ok) {
    const error = await toApiError(res);
    if (res.status === 401 && auth) {
      // 문구는 바뀔 수 있어 code로 판단한다. TOKEN_EXPIRED만 재발급하고 한 번 다시 보낸다
      if (error.code === 'TOKEN_EXPIRED' && !retried && (await refreshAccessToken())) {
        return request<T>(path, options, true, wakeRetried);
      }
      // TOKEN_INVALID·재발급 실패 등은 로그인 화면으로 (AuthProvider가 토큰 삭제를 구독)
      tokenStore.clear();
    }
    throw error;
  }

  // 비밀번호 찾기처럼 본문이 없는 202도 있다. res.json()은 빈 본문에서 예외를 던지므로 문자열로 먼저 읽는다
  const text = res.status === 204 ? '' : await res.text();
  const data = (text ? JSON.parse(text) : undefined) as T;
  return { data, headers: res.headers };
}

export async function get<T>(path: string, query?: RequestOptions['query'], auth = true): Promise<T> {
  return (await request<T>(path, { query, auth })).data;
}

export async function getPage<T>(path: string, query?: RequestOptions['query'], auth = true): Promise<PageResult<T>> {
  const { data, headers } = await request<T[]>(path, { query, auth });
  const nextAfterId = headers.get('X-Next-After-Id');
  return {
    items: data,
    hasNext: headers.get('X-Has-Next') === 'true',
    nextAfterId: nextAfterId ? Number(nextAfterId) : null,
  };
}
