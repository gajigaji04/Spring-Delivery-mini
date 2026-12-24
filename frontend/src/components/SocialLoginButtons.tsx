import { useState } from 'react';
import { socialApi, socialAuthorizeUrl, socialLabel } from '../api/social';
import { useAsync } from '../hooks/useAsync';
import { SocialLogo } from './SocialLogo';

// 모양과 문구는 각 공급자의 로그인 버튼 가이드를 따른다
const BRAND: Record<string, { className: string; login: string; signup: string }> = {
  kakao: { className: 'btn--kakao', login: '카카오 로그인', signup: '카카오로 시작하기' },
  google: { className: 'btn--google', login: 'Google 계정으로 로그인', signup: 'Google로 시작하기' },
};
// 국내 사용자가 많은 카카오를 먼저 보여 준다
const ORDER = ['kakao', 'google'];
const rank = (p: string) => (ORDER.indexOf(p) === -1 ? ORDER.length : ORDER.indexOf(p));

/**
 * 서버에 키가 설정된 공급자만 보여 주고, 목록을 받지 못하면 그리지 않는다.
 * 처음 로그인하면 고객으로 가입되므로 가입 화면에서도 문구만 바꿔 쓴다
 */
export function SocialLoginButtons({ variant = 'login' }: { variant?: 'login' | 'signup' }) {
  const { data: providers } = useAsync(() => socialApi.providers(), []);
  const [leaving, setLeaving] = useState(false);
  if (!providers || providers.length === 0) return null;

  return (
    <div style={{ marginTop: 24, display: 'flex', flexDirection: 'column', gap: 10 }}>
      <div className="divider-label">소셜 계정으로 계속하기</div>
      {[...providers].sort((a, b) => rank(a) - rank(b)).map((p) => (
        <button
          key={p}
          type="button"
          className={`btn btn--lg btn--block btn--social ${BRAND[p]?.className ?? 'btn--ghost'}`}
          disabled={leaving}
          onClick={() => {
            // 페이지가 이동해 메모리의 토큰이 사라지지만 돌아오면 다시 받는다
            setLeaving(true);
            window.location.assign(socialAuthorizeUrl(p));
          }}
        >
          <span className="btn--social__logo">
            <SocialLogo provider={p} />
          </span>
          {BRAND[p]?.[variant] ?? `${socialLabel(p)}로 ${variant === 'signup' ? '시작하기' : '로그인'}`}
        </button>
      ))}
      <p className="muted" style={{ fontSize: 13, margin: 0 }}>
        {variant === 'signup'
          ? '아이디·비밀번호 없이 고객 계정이 만들어집니다. 이미 가입한 소셜 계정이면 바로 로그인돼요.'
          : '처음이면 고객 계정이 만들어집니다. 기존 계정은 로그인 후 내 정보에서 연결하세요.'}
      </p>
    </div>
  );
}
