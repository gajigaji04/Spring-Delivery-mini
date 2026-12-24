/**
 * 비밀번호 재설정과 이메일 인증 링크의 토큰을 읽는다.
 * 토큰은 서버 로그에 남지 않도록 쿼리가 아니라 # 뒤에 있다. 형식이 다르면 null이다
 */
const TOKEN_FORMAT = /^[A-Za-z0-9_-]{43}$/;

export function readResetToken(hash: string): string | null {
  return readFragmentToken(hash).token;
}

/** invalid는 토큰이 있었지만 형식이 틀린 경우다. 메일 앱이 링크를 자른 것이라 직접 들어온 경우와 다르게 안내한다 */
export function readFragmentToken(hash: string): { token: string | null; invalid: boolean } {
  const params = new URLSearchParams(hash.startsWith('#') ? hash.slice(1) : hash);
  if (!params.has('token')) return { token: null, invalid: false };
  const token = params.get('token') ?? '';
  return TOKEN_FORMAT.test(token) ? { token, invalid: false } : { token: null, invalid: true };
}
