import { buildUrl, get, request } from './client';

/**
 * 로그인: 공급자에 다녀오면 서버가 Refresh 쿠키만 심고 /oauth/callback으로 보낸다. Access Token은 앱이 시작할 때 재발급받는다.
 * 연결: 먼저 연결 요청 쿠키를 받은 뒤 /oauth2/authorization/{provider}?mode=link로 이동한다.
 */
export type SocialProvider = 'kakao' | 'google' | (string & {});

export interface SocialAccounts {
  hasPassword: boolean;
  accounts: { provider: SocialProvider; linkedAt: string }[];
}

export const SOCIAL_LABELS: Record<string, string> = { kakao: '카카오', google: '구글' };

export function socialLabel(provider: string): string {
  return SOCIAL_LABELS[provider] ?? provider;
}

/** 공급자 동의 화면으로 가는 서버 주소 (fetch가 아니라 location 이동에 사용) */
export function socialAuthorizeUrl(provider: SocialProvider, mode?: 'link'): string {
  return buildUrl(`/oauth2/authorization/${encodeURIComponent(provider)}`, { mode });
}

export const socialApi = {
  /** 키가 설정된 공급자만 온다. 비어 있으면 버튼을 숨긴다 */
  providers: () => get<SocialProvider[]>('/api/users/social/providers', undefined, false),
  mine: () => get<SocialAccounts>('/api/users/me/social-accounts'),
  /** 연결 요청 쿠키(HttpOnly, 5분)를 받은 뒤 공급자로 이동 */
  startLink: async (provider: SocialProvider) => {
    await request(`/api/users/me/social-accounts/${encodeURIComponent(provider)}/link`, {
      method: 'POST',
      withCredentials: true,
    });
    window.location.assign(socialAuthorizeUrl(provider, 'link'));
  },
  unlink: (provider: SocialProvider) =>
    request(`/api/users/me/social-accounts/${encodeURIComponent(provider)}`, { method: 'DELETE' }),
};

export type OAuthCallbackResult =
  | { kind: 'login' }
  | { kind: 'linked'; provider: string }
  | { kind: 'error'; code: string };

/** 모르는 값은 실패로 본다 */
export function parseOAuthCallback(search: string): OAuthCallbackResult {
  const params = new URLSearchParams(search);
  const error = params.get('error');
  if (error) return { kind: 'error', code: /^[A-Z0-9_]{1,64}$/.test(error) ? error : 'OAUTH2_FAILED' };
  const result = params.get('result');
  if (result === 'login') return { kind: 'login' };
  if (result === 'linked') return { kind: 'linked', provider: params.get('provider') ?? '' };
  return { kind: 'error', code: 'OAUTH2_FAILED' };
}
