// localStorage는 XSS로 읽힐 수 있어 Access Token을 메모리에만 둔다. 새로고침하면 Refresh 쿠키로 다시 받는다
type Listener = (token: string | null) => void;

let accessToken: string | null = null;
const listeners = new Set<Listener>();

export const tokenStore = {
  get(): string | null {
    return accessToken;
  },
  set(token: string | null): void {
    if (token === accessToken) return;
    accessToken = token;
    listeners.forEach((l) => l(token));
  },
  clear(): void {
    this.set(null);
  },
  subscribe(listener: Listener): () => void {
    listeners.add(listener);
    return () => listeners.delete(listener);
  },
};
