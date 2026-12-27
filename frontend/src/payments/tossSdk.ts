import type { TossCheckout } from '../api/types';

/**
 * 토스페이먼츠 결제창 SDK v2. https://docs.tosspayments.com/sdk/v2/js
 * 첫 로딩이 느려지지 않도록 결제 버튼을 누를 때 한 번만 불러온다.
 * 결제창으로 이동하면 이 페이지의 상태가 사라지므로 승인에 필요한 값은 URL로 돌려받는다
 */
const SCRIPT_URL = 'https://js.tosspayments.com/v2/standard';
const LOAD_TIMEOUT_MS = 10_000;

interface TossPaymentInstance {
  requestPayment(request: {
    method: 'CARD';
    amount: { currency: 'KRW'; value: number };
    orderId: string;
    orderName: string;
    successUrl: string;
    failUrl: string;
    card?: { useEscrow?: boolean; flowMode?: 'DEFAULT' | 'DIRECT'; useCardPoint?: boolean; useAppCardOnly?: boolean };
  }): Promise<void>;
}

type TossPaymentsFactory = (clientKey: string) => {
  payment(options: { customerKey: string }): TossPaymentInstance;
};

declare global {
  interface Window {
    TossPayments?: TossPaymentsFactory;
  }
}

let loading: Promise<TossPaymentsFactory> | null = null;

/** 스크립트를 한 번만 불러옴. 실패하면 다음 호출에서 다시 시도 */
export function loadTossPayments(): Promise<TossPaymentsFactory> {
  if (window.TossPayments) return Promise.resolve(window.TossPayments);
  if (loading) return loading;

  loading = new Promise<TossPaymentsFactory>((resolve, reject) => {
    const script = document.createElement('script');
    script.src = SCRIPT_URL;
    script.async = true;
    const timer = setTimeout(() => fail(new Error('결제 모듈을 불러오지 못했습니다.')), LOAD_TIMEOUT_MS);
    function fail(error: Error) {
      clearTimeout(timer);
      script.remove();
      loading = null;
      reject(error);
    }
    script.onload = () => {
      clearTimeout(timer);
      if (window.TossPayments) resolve(window.TossPayments);
      else fail(new Error('결제 모듈을 불러오지 못했습니다.'));
    };
    script.onerror = () => fail(new Error('결제 모듈을 불러오지 못했습니다.'));
    document.head.appendChild(script);
  });
  return loading;
}

/** 토스가 붙이는 orderId와 겹치지 않도록 우리 주문 id는 order로 넣는다 */
export function tossReturnUrls(origin: string, orderId: number): { successUrl: string; failUrl: string } {
  return {
    successUrl: `${origin}/payments/toss/success?order=${orderId}`,
    failUrl: `${origin}/payments/toss/fail?order=${orderId}`,
  };
}

/** SDK를 불러오지 않고 이 앱의 가짜 결제창으로 간다. 결과는 실제와 같은 주소로 돌아온다 */
export function fakeTossCheckoutPath(checkout: TossCheckout, orderId: number): string {
  const q = new URLSearchParams({
    order: String(orderId),
    tossOrderId: checkout.tossOrderId,
    amount: String(checkout.amount),
    orderName: checkout.orderName,
  });
  return `/payments/fake-toss?${q.toString()}`;
}

/** 토스가 붙이는 이름과 같아야 한다 */
export function withTossSuccessParams(successUrl: string, paymentKey: string, tossOrderId: string, amount: number): string {
  const q = new URLSearchParams({ paymentKey, orderId: tossOrderId, amount: String(amount) });
  return `${successUrl}&${q.toString()}`;
}

export function withTossFailParams(failUrl: string, code: string, message: string, tossOrderId: string): string {
  const q = new URLSearchParams({ code, message, orderId: tossOrderId });
  return `${failUrl}&${q.toString()}`;
}

/** 성공하면 페이지가 이동해 이 Promise는 끝나지 않는다. PC에서 창을 닫으면 이동하지 않고 오류를 던진다 */
export async function openTossCardPayment(checkout: TossCheckout, orderId: number): Promise<void> {
  const TossPayments = await loadTossPayments();
  const payment = TossPayments(checkout.clientKey).payment({ customerKey: checkout.customerKey });
  await payment.requestPayment({
    method: 'CARD',
    amount: { currency: 'KRW', value: checkout.amount },
    orderId: checkout.tossOrderId,
    orderName: checkout.orderName,
    ...tossReturnUrls(window.location.origin, orderId),
    card: { useEscrow: false, flowMode: 'DEFAULT', useCardPoint: false, useAppCardOnly: false },
  });
}
