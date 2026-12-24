import type { Role } from '../api/types';

/**
 * 로그인 전에 막혔던 화면에 이 역할로 들어갈 수 있는지 확인한다.
 * 고객이 보던 화면을 관리자로 열면 안내만 보이기 때문이다. 규칙은 App.tsx의 RequireRole과 같아야 한다
 */
const ROLE_PREFIXES: { prefix: string; roles: Role[] }[] = [
  { prefix: '/cart', roles: ['CUSTOMER'] },
  { prefix: '/payments', roles: ['CUSTOMER'] },
  { prefix: '/orders', roles: ['CUSTOMER', 'OWNER'] },
  { prefix: '/owner', roles: ['OWNER'] },
  { prefix: '/admin', roles: ['ADMIN'] },
  { prefix: '/notifications', roles: ['CUSTOMER', 'OWNER', 'ADMIN'] },
  { prefix: '/me', roles: ['CUSTOMER', 'OWNER', 'ADMIN'] },
];

function matches(path: string, prefix: string): boolean {
  return path === prefix || path.startsWith(`${prefix}/`) || path.startsWith(`${prefix}?`);
}

export function canRoleVisit(path: string, role: Role): boolean {
  // //evil.com 같은 외부 주소로 보내지 않는다
  if (!path.startsWith('/') || path.startsWith('//')) return false;
  const rule = ROLE_PREFIXES.find((r) => matches(path, r.prefix));
  // 로그인이나 가입 화면으로는 돌려보내지 않는다
  return rule != null && rule.roles.includes(role);
}

/** 이전 화면이 역할에 맞지 않으면 역할의 첫 화면으로 보낸다 */
export function postLoginPath(from: string | undefined, role: Role, roleHome: Record<Role, string>): string {
  return from && canRoleVisit(from, role) ? from : roleHome[role];
}
