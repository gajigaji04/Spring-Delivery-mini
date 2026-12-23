/**
 * 운영 관리 모듈(backoffice) 사용 여부 — 기존 서버와 따로 떠야 하는 앱이라, 없는 배포에서는 메뉴·화면을 숨김
 * 값은 빌드할 때 정해짐 (.env의 VITE_BACKOFFICE_ENABLED=true)
 */
export const BACKOFFICE_ENABLED = import.meta.env.VITE_BACKOFFICE_ENABLED === 'true';

export const CODE_MAX = 50;
export const CODE_NAME_MAX = 100;
export const SORT_ORDER_MAX = 9999;

/** 서버 CodeRequests와 같은 규칙 — 통과하면 null, 아니면 화면에 보일 안내 문장 */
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

/** 입력 칸은 문자열 — 빈 칸을 Number()로 바꾸면 0이 되므로 숫자 모양부터 확인 */
export function sortOrderError(value: string): string | null {
  return /^\d+$/.test(value.trim()) && Number(value) <= SORT_ORDER_MAX
    ? null
    : `정렬 순서는 0~${SORT_ORDER_MAX} 사이 숫자로 입력해 주세요.`;
}

/** 새 코드의 기본 정렬 순서 — 맨 뒤, 사이에 끼워 넣을 수 있게 10 간격 */
export function nextSortOrder(codes: { sortOrder: number }[]): number {
  const last = codes.reduce((max, c) => Math.max(max, c.sortOrder), 0);
  return Math.min((Math.floor(last / 10) + 1) * 10, SORT_ORDER_MAX);
}
