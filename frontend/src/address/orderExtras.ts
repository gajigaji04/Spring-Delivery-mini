import type { AddressInput } from './validateAddress';

/**
 * 데모 서비스에 실제 집 주소가 저장되지 않도록 기본으로 쓰는 가짜 주소.
 * 00000은 실제로 없는 우편번호이고 서버의 형식 검증은 통과한다
 */
export const DEMO_ADDRESS: AddressInput = {
  zipCode: '00000',
  roadAddress: '체험용 주소 (실제 배달되지 않음)',
  detailAddress: '',
};

/** 서버의 Order.DELIVERY_REQUEST_MAX와 같아야 한다 */
export const DELIVERY_REQUEST_MAX = 100;

/** 눌러서 바로 채우는 자주 쓰는 요청 */
export const REQUEST_PRESETS = [
  '문 앞에 두고 벨 눌러 주세요',
  '문 앞에 두고 노크해 주세요',
  '직접 받을게요',
  '벨 누르지 말아 주세요',
];

// eslint-disable-next-line no-control-regex
const CONTROL_CHARS = /[\u0000-\u001f\u007f]/;

/** 문제가 없으면 null. 규칙은 서버와 같아야 한다 */
export function validateDeliveryRequest(value: string): string | null {
  const v = value.trim();
  if (v.length > DELIVERY_REQUEST_MAX) return `요청사항은 ${DELIVERY_REQUEST_MAX}자 이하여야 합니다.`;
  if (CONTROL_CHARS.test(v)) return '사용할 수 없는 문자가 있습니다.';
  return null;
}
