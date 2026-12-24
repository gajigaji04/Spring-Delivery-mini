/** backoffice는 따로 띄우는 앱이라 없는 배포에서는 메뉴와 화면을 숨긴다. 값은 빌드할 때 정해진다 */
export const BACKOFFICE_ENABLED = import.meta.env.VITE_BACKOFFICE_ENABLED === 'true';

export const CODE_MAX = 50;
export const CODE_NAME_MAX = 100;
export const SORT_ORDER_MAX = 9999;

/** 통과하면 null. 규칙은 서버의 CodeRequests와 같아야 한다 */
export function codeError(code: string): string | null {
  return /^[A-Z][A-Z0-9_]{0,49}$/.test(code)
    ? null
    : `코드는 영문 대문자로 시작하고 대문자·숫자·밑줄만 ${CODE_MAX}자까지 쓸 수 있습니다.`;
}

export function nameError(name: string): string | null {
  const trimmed = name.trim();
  if (!trimmed) return '이름을 입력해 주세요.';
  return trimmed.length > CODE_NAME_MAX ? `이름은 ${CODE_NAME_MAX}자 이하로 입력해 주세요.` : null;
}

/** 빈 칸을 Number()로 바꾸면 0이 되므로 숫자인지 먼저 확인한다 */
export function sortOrderError(value: string): string | null {
  return /^\d+$/.test(value.trim()) && Number(value) <= SORT_ORDER_MAX
    ? null
    : `정렬 순서는 0~${SORT_ORDER_MAX} 사이 숫자로 입력해 주세요.`;
}

/** 나중에 사이에 끼워 넣을 수 있도록 10씩 띄운다 */
export function nextSortOrder(codes: { sortOrder: number }[]): number {
  const last = codes.reduce((max, c) => Math.max(max, c.sortOrder), 0);
  return Math.min((Math.floor(last / 10) + 1) * 10, SORT_ORDER_MAX);
}
