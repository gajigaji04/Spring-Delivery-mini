import { useEffect, useState } from 'react';
import { readFragmentToken } from './passwordResetToken';

/**
 * 메일 링크의 토큰을 읽고, 방문 기록에 남지 않도록 주소에서 지운다.
 * 렌더 중에 지우면 React가 렌더를 다시 시작했을 때 빈 주소를 읽어 토큰이 사라진다.
 * 배포에서 재설정 링크가 이메일 입력 화면으로 열린 원인이었다. 그래서 렌더에서는 읽기만 하고 useEffect에서 지운다.
 */
export function useFragmentToken(): { token: string | null; invalid: boolean } {
  const [state] = useState(() => readFragmentToken(window.location.hash));

  useEffect(() => {
    if (!window.location.hash) return;
    // React Router가 쓰는 history.state를 지우면 뒤로 가기가 어긋난다
    const { pathname, search } = window.location;
    window.history.replaceState(window.history.state, '', pathname + search);
  }, []);

  return state;
}
