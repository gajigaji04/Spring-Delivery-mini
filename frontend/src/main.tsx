import { StrictMode } from 'react';
import { createRoot } from 'react-dom/client';
import { BrowserRouter } from 'react-router-dom';
import { App } from './App';
import { serverWake } from './api/client';
import { AuthProvider } from './auth/AuthContext';
import { CartProvider } from './cart/CartContext';
import { ServerWakeBanner } from './components/ServerWakeBanner';
import { ToastProvider } from './components/Toast';
import { OwnerProvider } from './owner/OwnerContext';
import './styles/tokens.css';
import './styles/base.css';
import './styles/owner.css';
import './styles/admin.css';

// 서버가 절전 중이면 깨어날 때까지 첫 요청을 미룬다
void serverWake.ensureAwake();

createRoot(document.getElementById('root')!).render(
  <StrictMode>
    <BrowserRouter>
      <ServerWakeBanner />
      <ToastProvider>
        <AuthProvider>
          <CartProvider>
            <OwnerProvider>
              <App />
            </OwnerProvider>
          </CartProvider>
        </AuthProvider>
      </ToastProvider>
    </BrowserRouter>
  </StrictMode>,
);

// 한글 웹폰트 CSS가 커서 첫 화면을 그린 뒤에 받는다
void import('./styles/fonts');
