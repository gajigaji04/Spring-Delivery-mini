/** 자체 헤더가 있는 화면. 앱 헤더까지 그리면 로고와 로그인 링크가 두 줄로 겹친다 */
const BARE_PATHS = new Set(['/', '/login', '/signup', '/password-reset', '/email-verification', '/oauth/callback']);

export function isBarePath(pathname: string): boolean {
  // 끝 슬래시(/password-reset/)로 들어와도 같은 화면
  const p = pathname.length > 1 ? pathname.replace(/\/+$/, '') : pathname;
  return BARE_PATHS.has(p);
}
