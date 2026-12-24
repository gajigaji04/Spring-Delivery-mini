import { tokenStore } from '../auth/tokenStore';
import { ApiError, STREAM_BASE_URL, buildUrl, refreshAccessToken, toApiError } from './client';
import type { OwnerOrderEvent } from './types';

/* 사장님 실시간 주문 알림(SSE) 연결.
   EventSource는 헤더를 붙일 수 없어 토큰을 URL에 넣어야 하고, 그러면 접근 로그에 남는다. 그래서 fetch로 받는다.
   재연결은 owner/orderStreamController.ts가 한다 */

const STREAM_PATH = '/api/owner/order-events';

export interface SseMessage {
  event: string;
  data: string;
  id: string | null;
}

/** 조각이 줄 중간에서 끊겨도 다음 조각과 이어서 해석한다 */
export class SseParser {
  private buffer = '';
  private event = '';
  private data: string[] = [];
  private id: string | null = null;

  push(chunk: string): SseMessage[] {
    this.buffer += chunk;
    const out: SseMessage[] = [];
    let newline: number;
    while ((newline = this.buffer.indexOf('\n')) >= 0) {
      let line = this.buffer.slice(0, newline);
      this.buffer = this.buffer.slice(newline + 1);
      if (line.endsWith('\r')) line = line.slice(0, -1);
      this.handleLine(line, out);
    }
    return out;
  }

  private handleLine(line: string, out: SseMessage[]): void {
    if (line === '') {
      // 빈 줄이면 이벤트가 끝난 것이다. 데이터가 없는 이벤트는 표준대로 버린다
      if (this.data.length > 0) out.push({ event: this.event || 'message', data: this.data.join('\n'), id: this.id });
      this.event = '';
      this.data = [];
      return;
    }
    if (line.startsWith(':')) return; // 주석(서버 하트비트 :ping)
    const colon = line.indexOf(':');
    const field = colon < 0 ? line : line.slice(0, colon);
    let value = colon < 0 ? '' : line.slice(colon + 1);
    if (value.startsWith(' ')) value = value.slice(1);
    if (field === 'event') this.event = value;
    else if (field === 'data') this.data.push(value);
    else if (field === 'id') this.id = value;
  }
}

export interface StreamHandlers {
  /** 서버가 connected 이벤트를 보냄 = 구독 성공 */
  onOpen: () => void;
  onEvent: (event: OwnerOrderEvent) => void;
  /** 하트비트를 포함해 무엇이든 받으면 부른다. 조용히 끊긴 연결을 찾는 데 쓴다 */
  onActivity: () => void;
}

/** 권한이 없는 경우처럼 다시 연결해도 같은 오류라 멈춘다 */
export function isFatalStreamError(error: unknown): boolean {
  return error instanceof ApiError && (error.status === 401 || error.status === 403 || error.status === 404);
}

async function fetchStream(signal: AbortSignal): Promise<Response> {
  const headers: Record<string, string> = { Accept: 'text/event-stream' };
  const token = tokenStore.get();
  if (token) headers['Authorization'] = `Bearer ${token}`;
  return fetch(buildUrl(STREAM_PATH, undefined, STREAM_BASE_URL), { headers, signal, cache: 'no-store' });
}

/** 서버가 정상 종료하면 resolve, 실패하면 reject. 토큰이 만료됐으면 재발급하고 한 번 더 시도한다 */
export async function openOrderStream(signal: AbortSignal, handlers: StreamHandlers): Promise<void> {
  let res = await fetchStream(signal);
  if (res.status === 401) {
    const error = await toApiError(res);
    if (error.code !== 'TOKEN_EXPIRED' || !(await refreshAccessToken())) {
      tokenStore.clear(); // 다른 API와 같이 로그인 화면으로 (AuthProvider가 구독)
      throw error;
    }
    res = await fetchStream(signal);
  }
  if (!res.ok) throw await toApiError(res);
  if (!res.body) throw new Error('응답 본문을 읽을 수 없습니다.');

  const reader = res.body.pipeThrough(new TextDecoderStream()).getReader();
  const parser = new SseParser();
  try {
    for (;;) {
      const { value, done } = await reader.read();
      if (done) return;
      handlers.onActivity();
      for (const message of parser.push(value)) {
        if (message.event === 'connected') handlers.onOpen();
        else if (message.event === 'order') handlers.onEvent(JSON.parse(message.data) as OwnerOrderEvent);
      }
    }
  } finally {
    reader.releaseLock();
  }
}
