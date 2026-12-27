import { ApiError } from '../api/client';

/** 토스가 paymentKey, orderId(토스 주문번호), amount를 붙이고 order(주문 id)는 우리가 붙인다 */
export interface TossSuccessParams {
  orderId: number;
  paymentKey: string;
  tossOrderId: string;
  amount: number;
}

export function parseSuccessParams(search: string): TossSuccessParams | null {
  const q = new URLSearchParams(search);
  const orderId = Number(q.get('order'));
  const amount = Number(q.get('amount'));
  const paymentKey = q.get('paymentKey');
  const tossOrderId = q.get('orderId');
  if (!Number.isSafeInteger(orderId) || orderId <= 0) return null;
  if (!Number.isSafeInteger(amount) || amount <= 0) return null;
  if (!paymentKey || !tossOrderId) return null;
  return { orderId, paymentKey, tossOrderId, amount };
}

/** 구매자가 결제를 취소한 코드. 실패 주소로 이동하면 앞의 것, 이동 없이 SDK가 오류를 던지면 뒤의 것이 온다 */
const CANCEL_CODES = ['PAY_PROCESS_CANCELED', 'USER_CANCEL'];

export interface TossFailParams {
  orderId: number | null;
  code: string | null;
  message: string | null;
}

export function parseFailParams(search: string): TossFailParams {
  const q = new URLSearchParams(search);
  const orderId = Number(q.get('order'));
  return {
    orderId: Number.isSafeInteger(orderId) && orderId > 0 ? orderId : null,
    code: q.get('code'),
    message: q.get('message'),
  };
}

/** 토스의 message는 사용자에게 보여 줘도 되는 문구다 */
export function failMessage(params: TossFailParams): string {
  if (params.code && CANCEL_CODES.includes(params.code)) return '결제를 취소했습니다. 결제되지 않았습니다.';
  return params.message ? `결제하지 못했습니다: ${params.message}` : '결제하지 못했습니다. 결제되지 않았습니다.';
}

/** 결제창(SDK)이 던진 오류의 안내 문구. SDK 오류가 아니면 null */
export function sdkFailMessage(error: unknown): string | null {
  if (error instanceof ApiError || typeof error !== 'object' || error === null) return null;
  const { code, message } = error as { code?: unknown; message?: unknown };
  if (typeof code !== 'string') return null;
  return failMessage({ orderId: null, code, message: typeof message === 'string' ? message : null });
}

/** 결과를 모르는 오류. 결제창을 다시 열면 새 결제가 되므로 같은 요청만 다시 보낸다 */
export function isRetryableConfirmError(error: unknown): boolean {
  if (!(error instanceof ApiError)) return true;
  return error.code === 'PG_RESULT_UNKNOWN' || error.code === 'PAYMENT_IN_PROGRESS' || error.code === 'PAYMENT_UNAVAILABLE';
}

/** delays 간격으로 다시 시도하고 마지막 오류는 그대로 던진다 */
export async function confirmWithRetry<T>(
  confirm: () => Promise<T>,
  delays: number[] = [1000, 2000, 4000],
  sleep: (ms: number) => Promise<void> = (ms) => new Promise((r) => setTimeout(r, ms)),
): Promise<T> {
  for (let attempt = 0; ; attempt++) {
    try {
      return await confirm();
    } catch (error) {
      if (attempt >= delays.length || !isRetryableConfirmError(error)) throw error;
      await sleep(delays[attempt]);
    }
  }
}
