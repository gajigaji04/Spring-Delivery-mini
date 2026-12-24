/**
 * 카카오 우편번호 서비스. https://postcode.map.kakao.com/guide
 * 첫 로딩이 느려지지 않도록 주소 검색을 누를 때 한 번만 불러온다
 */
// 쿼리 파라미터를 붙이면 "허용되지 않는 파라미터" 오류가 난다
const SCRIPT_URL = 'https://t1.kakaocdn.net/mapjsapi/bundle/postcode/prod/postcode.v2.js';
const LOAD_TIMEOUT_MS = 10_000;

/** oncomplete로 받는 값 중 쓰는 것만 */
export interface PostcodeData {
  zonecode: string; // 5자리 우편번호
  roadAddress: string;
  autoRoadAddress: string; // 지번 주소를 골랐을 때 대응하는 도로명 주소
  userSelectedType: 'R' | 'J';
  bname: string; // 법정동·법정리
  buildingName: string;
  apartment: 'Y' | 'N';
}

interface PostcodeInstance {
  embed(element: HTMLElement, options?: { autoClose?: boolean }): void;
}

interface PostcodeConstructor {
  new (options: { oncomplete: (data: PostcodeData) => void; width?: string; height?: string }): PostcodeInstance;
}

// daum은 예전 코드를 위한 별칭이다
declare global {
  interface Window {
    kakao?: { Postcode?: PostcodeConstructor };
    daum?: { Postcode?: PostcodeConstructor };
  }
}

function loadedPostcode(): PostcodeConstructor | undefined {
  return window.kakao?.Postcode ?? window.daum?.Postcode;
}

let loading: Promise<PostcodeConstructor> | null = null;

/** 스크립트를 한 번만 불러옴. 실패하면 다음 호출에서 다시 시도 */
export function loadPostcode(): Promise<PostcodeConstructor> {
  const ready = loadedPostcode();
  if (ready) return Promise.resolve(ready);
  if (loading) return loading;

  loading = new Promise<PostcodeConstructor>((resolve, reject) => {
    const script = document.createElement('script');
    script.src = SCRIPT_URL;
    script.async = true;
    const timer = setTimeout(() => fail(new Error('timeout')), LOAD_TIMEOUT_MS);
    const fail = (error: Error) => {
      clearTimeout(timer);
      script.remove();
      loading = null;
      reject(error);
    };
    script.onload = () => {
      const Postcode = loadedPostcode();
      if (!Postcode) {
        fail(new Error('missing'));
        return;
      }
      clearTimeout(timer);
      resolve(Postcode);
    };
    script.onerror = () => fail(new Error('load error'));
    document.head.appendChild(script);
  });
  return loading;
}

/** 지번을 골라도 도로명으로 저장하고, 건물명은 공식 가이드처럼 괄호로 붙인다 */
export function toRoadAddress(data: PostcodeData): string {
  const road = data.roadAddress || data.autoRoadAddress;
  const extras: string[] = [];
  // 리 단위는 주소에 이미 들어 있다
  if (data.bname && /[동로가]$/.test(data.bname)) extras.push(data.bname);
  if (data.buildingName && data.apartment === 'Y') extras.push(data.buildingName);
  return extras.length > 0 ? `${road} (${extras.join(', ')})` : road;
}
