import { Route, Routes } from 'react-router-dom';
import { BACKOFFICE_ENABLED } from './admin/commonCodes';
import { RequireRole } from './auth/RequireRole';
import { Layout } from './components/Layout';
import { pages } from './routes/pages';

const P = pages;

export function App() {
  return (
    <Routes>
      <Route element={<Layout />}>
        {/* 랜딩: 비로그인 방문자용 사장님 소개, 로그인 사용자는 역할별 첫 화면으로 이동 */}
        <Route index element={<P.landing />} />
        <Route path="stores" element={<P.stores />} />
        <Route path="stores/:id" element={<P.storeDetail />} />
        <Route path="login" element={<P.login />} />
        <Route path="signup" element={<P.signup />} />
        {/* 서버가 ?result= 또는 ?error=를 붙여 보낸다 */}
        <Route path="oauth/callback" element={<P.oauthCallback />} />
        {/* 메일 링크는 서버 로그에 토큰이 남지 않도록 #token=을 붙인다 */}
        <Route path="password-reset" element={<P.passwordReset />} />
        {/* 다른 기기에서 메일을 열 수 있어 로그인 없이 연다 */}
        <Route path="email-verification" element={<P.emailVerification />} />

        <Route path="cart" element={<RequireRole roles={['CUSTOMER']}><P.cart /></RequireRole>} />
        <Route path="orders" element={<RequireRole roles={['CUSTOMER', 'OWNER']}><P.orders /></RequireRole>} />
        <Route path="orders/:id" element={<RequireRole roles={['CUSTOMER', 'OWNER']}><P.orderDetail /></RequireRole>} />
        <Route path="payments" element={<RequireRole roles={['CUSTOMER']}><P.payments /></RequireRole>} />
        {/* 토스 결제창에서 돌아오면 페이지가 새로 열리므로 로그인을 복구한 뒤 표시한다 */}
        <Route path="payments/toss/success" element={<RequireRole roles={['CUSTOMER']}><P.tossSuccess /></RequireRole>} />
        <Route path="payments/toss/fail" element={<RequireRole roles={['CUSTOMER']}><P.tossFail /></RequireRole>} />
        {/* 서버가 가짜 PG 모드일 때만 쓴다 */}
        <Route path="payments/fake-toss" element={<RequireRole roles={['CUSTOMER']}><P.fakeTossCheckout /></RequireRole>} />
        <Route path="notifications" element={<RequireRole><P.notifications /></RequireRole>} />
        <Route path="me" element={<RequireRole><P.me /></RequireRole>} />

        <Route path="owner" element={<RequireRole roles={['OWNER']}><P.ownerHome /></RequireRole>} />
        <Route path="owner/orders" element={<RequireRole roles={['OWNER']}><P.ownerOrders /></RequireRole>} />
        <Route path="owner/stores" element={<RequireRole roles={['OWNER']}><P.ownerStores /></RequireRole>} />
        <Route path="owner/settlements" element={<RequireRole roles={['OWNER']}><P.ownerSettlements /></RequireRole>} />

        <Route path="admin/settlements" element={<RequireRole roles={['ADMIN']}><P.adminSettlements /></RequireRole>} />
        <Route path="admin/payments" element={<RequireRole roles={['ADMIN']}><P.adminPayments /></RequireRole>} />
        <Route path="admin/reconciliation" element={<RequireRole roles={['ADMIN']}><P.adminReconciliation /></RequireRole>} />
        <Route path="admin/outbox" element={<RequireRole roles={['ADMIN']}><P.adminOutbox /></RequireRole>} />
        <Route path="admin/owner-applications" element={<RequireRole roles={['ADMIN']}><P.adminOwnerApplications /></RequireRole>} />
        {/* backoffice가 함께 떠 있는 배포에서만 보인다 */}
        {BACKOFFICE_ENABLED && (
          <Route path="admin/lookup" element={<RequireRole roles={['ADMIN']}><P.adminLookup /></RequireRole>} />
        )}
        {BACKOFFICE_ENABLED && (
          <Route path="admin/statistics" element={<RequireRole roles={['ADMIN']}><P.adminStatistics /></RequireRole>} />
        )}
        {BACKOFFICE_ENABLED && (
          <Route path="admin/codes" element={<RequireRole roles={['ADMIN']}><P.adminCodes /></RequireRole>} />
        )}

        <Route path="*" element={<P.notFound />} />
      </Route>
    </Routes>
  );
}
