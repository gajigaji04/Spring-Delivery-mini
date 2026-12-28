# Frontend (#70)

React 19 + TypeScript + Vite 7 + React Router 7. 디자인은 **점주 콘솔 V3**(2026-11-21, claude.ai 디자인 캔버스 — 로그인·홈·주문·정산 + 디자인 시스템) 기준.

화면 스크린샷(로그인·사장님 정산·가짜 PG 결제창·고객 주문 상세·관리자 결제·관리자 대사)은 루트 [README "화면"](../README.md#화면), 파일은 `docs/images/`.

## 실행
```bash
cp .env.example .env      # VITE_API_BASE_URL (기본 http://localhost:8090, compose 앱이면 8091)
npm install
npm run dev               # http://localhost:5173 고정 — 백엔드 CORS 기본 허용 출처
npm test                  # vitest (계산 함수·API 클라이언트 + 화면 테스트)
npm run build             # tsc 타입 검사 + 프로덕션 빌드
```

## 구조
| 경로 | 내용 |
|---|---|
| `src/api/client.ts` | fetch 래퍼: Bearer 헤더, 오류 → `ApiError`(status·code·traceId), 목록 헤더(`X-Has-Next`·`X-Next-After-Id`) 파싱, 401 `TOKEN_EXPIRED`만 재발급 후 1번 재시도 |
| `src/api/endpoints.ts` · `types.ts` | 화면에서 쓰는 API와 응답 타입 (기준 `docs/api.md`) |
| `src/api/errorMessages.ts` | 오류 코드(`code`)별 사용자 문구(`userMessage`) — `ErrorMessage`·토스트가 사용. 매핑 없으면 서버 `message` (#77) |
| `src/address/` | 다음 우편번호 스크립트 지연 로딩(`postcode.ts`, '주소 검색'을 누를 때 처음 1번), 주소 검증(`validateAddress.ts`, 서버 `DeliveryAddress`와 같은 규칙) (#77) |
| `src/auth/` | Access Token 메모리 보관(`tokenStore`), 앱 시작 시 refresh 1번, 역할별 화면 가드(`RequireRole`, 최종 판단은 서버 403) |
| `src/cart/` | 장바구니 — 한 매장 메뉴만, 같은 메뉴는 합침 (서버 400 규칙과 동일). 회원별 `localStorage`(`cart:v1:{회원 id}`, `cartStorage.ts`)에 저장해 새로고침에도 유지 — 계정을 바꾸면 그 회원 것만 보이고, 로그아웃하면 화면에서만 비움(같은 회원 재로그인 시 복원), 주문 완료·비우기면 키 삭제. 장바구니 화면은 담은 메뉴를 `GET /api/menus/{id}`로 다시 확인(`cartValidation.ts`) — 404·다른 매장이면 "판매 종료" 안내 + "판매 종료 메뉴 빼기"(남은 메뉴 이름·가격도 최신화), 그동안 주문 버튼 막음. 사장님 메뉴 삭제·데모 데이터 초기화(메뉴 id 교체)를 브라우저 저장 장바구니가 모르기 때문. 네트워크 오류·5xx는 막지 않음(최종 판단은 주문 API 404 `MENU_NOT_FOUND`) |
| `src/orders/` · `src/hooks/usePolling.ts` | 고객 주문 상태 자동 갱신 규칙(`orderLive.ts`) — 아래 "고객 주문 상태 자동 갱신" |
| `src/routes/pages.ts` | 화면별 지연 로딩 + 미리 받기(`preloadPage`, `preloadWhenIdle`). 이미 받은 화면은 대기 화면 없이 첫 렌더에 바로 그림 |
| `src/components/` | `Layout`(헤더 알약 메뉴·매장 전환·계정 메뉴, 960px 이하 하단 탭바), `AuthShell`(로그인·가입·비밀번호 찾기·이메일 인증·소셜 결과 화면 — 자체 헤더라 `routes/layoutPaths.isBarePath`로 앱 헤더 제외), `BootScreen`, `Toast`, `Icons`(인라인 SVG), `PrefetchLink`, `DelayedSpinner`(0.4초 지연), `Money`·`won`(₩, tabular-nums), `ErrorMessage`(문의 코드 = traceId), `Pager`, `AddressFields`(우편번호·도로명은 검색 결과로, 상세만 입력) |
| `src/owner/` | `OwnerContext`(내 매장·선택 매장·주문 목록·수락/배달 완료 — 주문은 **선택 매장만** `GET /api/stores/{id}/orders`로 받음(서버가 본인 매장 확인, 2026-11-24), 매장을 바꾸면 다시 조회), `useStoreSettlements`(선택 매장 최근 n일 정산), `derive.ts`(오늘 집계·14일 매출·주간 묶음·CSV — 순수 함수, 테스트 대상) |
| `src/pages/` | 랜딩(`/`, 사장님 소개) / 고객: 매장(`/stores`)·매장 상세·장바구니·주문(keyset)·주문 상세(결제·취소)·결제 내역·사장님 전환 신청(내 정보) / 사장님: 홈(`/owner`)·주문 관리(`/owner/orders`)·정산(`/owner/settlements`)·매장 정보·메뉴 등록(`/owner/stores`) / 관리자: 정산 확정·지급, 사장님 전환 승인·거절, Outbox 재발행 / 공통: 로그인·가입(항상 고객)·알림·내 정보 |
| `src/styles/` | `tokens.css`(디자인 토큰), `base.css`(공통 컴포넌트 + 고객·관리자 화면이 쓰는 기존 클래스), `owner.css`(사장님 화면·로그인), `fonts.ts`(웹폰트, 첫 렌더 뒤 로드) |

### 화면 테스트 (React Testing Library, 2026-12-23)
- 도구는 `src/test/renderApp.tsx`: 로그인된 회원으로 화면을 그리고 `fetch`만 가짜로 바꿈 → 로그인 복구·API 클라이언트·`OwnerContext`·토스트는 실제 코드. 준비하지 않은 API를 부르면 테스트 실패
- 화면 테스트 파일만 첫 줄에 `// @vitest-environment jsdom` — 계산 함수 테스트는 지금처럼 브라우저 흉내 없이 빠르게 실행
- 지금 있는 것: 사장님 주문 관리(단계 진행·409·필터·거절), 주문 상세(상태별 버튼·취소 경합·자동 갱신), 내 매장 정보 수정
- 기준: 계산은 순수 함수 테스트로, 화면 테스트는 버튼 노출·클릭 결과·오류 안내처럼 화면이 있어야 보이는 것만. CSS는 적용되지 않으므로 배치·모양은 브라우저로 확인
- `jsdom`은 29 고정(30부터 Node 24.15 이상 필요), `jest-dom`은 쓰지 않음(기본 단언으로 충분)

### 디자인 적용 (점주 콘솔 V3)
- 토큰: 오트 배경 `#F6F4EF` → 흰 면 → 연한 상태 면, 토마토(`#FF5B37`·버튼 `#CF3E1E`)는 "지금 해야 할 일"에만, 잉크 다크 패널(돈)은 화면당 하나. 라이트 전용(다크 모드 없음)
- 상태 칩: 수락 대기(`PAYMENT_COMPLETED`)·조리 대기(`ORDER_ACCEPTED`, 고객 화면은 "주문 수락")·조리 중(`COOKING`)·배달 중(`DELIVERING`)·배달 완료·취소·결제 대기(`ORDER_REQUEST`, 사장님은 처리 불가) / 정산 예정(`PENDING`)·입금 대기(`CONFIRMED`)·지급 완료(`PAID`)
- 로그인 후 역할별 첫 화면: 고객 `/stores`, 사장님 `/owner`, 관리자 `/admin/settlements` (막혔던 화면이 있으면 그리로)
- 고객·관리자 화면은 별도 디자인이 없어 구조는 그대로 두고 공통 클래스(`btn`·`card`·`badge`·표)를 디자인 시스템 모양으로 바꿈
- 디자인과 다른 점(백엔드 기준): **지급 실패** 상태 없음(정산 상태는 3개) → 정산 예정 카드는 확정 전·입금 대기 2칸. 지급일 "D+2" 대신 실제 `paidAt`. 수수료율은 매장 요율 API가 없어 기간 합계(수수료 ÷ 매출)로 표시. 환불 차감·이월이 있으면 계산 블록 아래·전표에 별도 표시. 로그인 화면 "시연 계정으로 체험하기"(고객·사장님·관리자)는 서버 `GET /api/users/demo-accounts`가 계정을 줄 때만(데모 배포) — 고객·사장님은 아이디·공개 비밀번호를 채우고, 관리자는 `POST /api/users/demo-login/admin`으로 바로 로그인(관리자 비밀번호를 빌드에 넣지 않음). 데모 관리자는 이벤트(Outbox) 탭을 숨김. 서비스명은 `Delivery mini`
- 사장님 홈 계산: 오늘 매출 = 오늘 생성된 주문 중 결제 완료·배달 중·배달 완료 합계(결제 전·취소 제외), 14일 매출도 같은 기준(주문 생성일). 정산 예정액 = 최근 14일 `PENDING` 정산액 합

### 랜딩 (`/`, #77 브랜치에서 추가)
- 공식 홈페이지: 헤더(스크롤 시 배경, 860px 이하 햄버거 메뉴) → 첫 화면(고객 결제 + 사장님 콘솔 목업) → 서비스 소개(기존 → 개선 비교) → 주요 기능(고객·사장님 탭, 기능마다 화면 목업) → 주문·결제·정산 흐름 → 이용 안내(고객·사장님 단계) → 마무리 CTA → 바닥글
- 비로그인만 표시, 로그인 사용자는 역할별 첫 화면(`ROLE_HOME`)으로 이동(세션 복구 중 `BootScreen`). 매장 목록은 `/stores`. 인증 로직은 그대로
- 내용 원칙: 실제 구현된 기능만, 통계·후기·회사 정보·약관 링크 없음(약관·개인정보 처리방침 페이지가 생기면 바닥글에 추가). 목업 금액·매장명은 예시, 알림 문구는 서버 `NotificationService`와 같은 형식, 상태 문구는 `format.tsx`와 같음
- 구조: `landing/LandingHeader.tsx`(메뉴·섹션 이동 — 주소를 바꾸지 않고 스크롤 + 섹션으로 포커스), `landing/mockups.tsx`, `landing/Reveal.tsx`·`landing/motion.ts`(공유 IntersectionObserver 등장, 카운트업, 화면별 title·description), 스타일 `styles/landing.css`(랜딩 청크에서만 로드: CSS 26 kB·JS 26 kB, gzip 6·8 kB)
- 애니메이션 라이브러리는 추가하지 않음(Framer Motion 미설치 — 등장·순차·카운트업은 CSS 전환으로 충분). `prefers-reduced-motion`이면 진입·등장·반복 애니메이션 없이 최종 상태
- 접근성: 본문 건너뛰기 링크, h1 1개 + 섹션 h2·h3, 탭은 WAI-ARIA Tabs(화살표·Home·End), 모바일 메뉴 `aria-expanded`·Esc 닫기·포커스 복귀·닫힘 시 `inert`, 목업은 `role="img"` + 설명, 포커스 테두리 `:focus-visible`, 주요 터치 영역 44px 이상
- SEO: `index.html` 기본 title·description·Open Graph(`og:image`·`og:url`은 공유 이미지·배포 도메인이 정해지면 추가), 파비콘 `public/favicon.svg`(기존 로고). 랜딩을 떠나면 title은 `Delivery mini`로 바뀜 — 다른 화면별 title은 아직 없음
- 디자인 캔버스에 시안이 없어 디자인 시스템(토큰·칩·버튼)으로 구현

### 고객 매장 목록 (`/stores`, #77 브랜치에서 개선)
- 카드 그리드(모바일 1열 가로형 카드 · 600px 2열 · 1024px 3열 · 1280px 4열), 검색(매장 이름 + 메뉴 이름, 공백·대소문자 무시), 필터(전체·주문 가능·신규 매장), 정렬(등록순·최신 등록순·이름순·메뉴 많은 순), 조건 초기화, 로딩 스켈레톤·매장 없음·결과 없음·오류 + 다시 시도
- 조건은 URL 쿼리(`?q=&filter=&sort=`, 기본값은 생략)에 둬 매장 상세에서 뒤로 와도 유지. 입력은 `replace`로 방문 기록을 쌓지 않음
- **표시하는 정보는 API에 있는 것만**: 매장 이름·등록일(30일 이내 '신규'), 메뉴 API로 계산한 메뉴 수·최저가·대표 메뉴 3개. 카테고리·이미지·영업 상태·주소·평점·배달 시간은 서버에 없어 표시하지 않음 → 이미지 자리는 이름 첫 글자 + 브랜드 톤 기본 커버(`stores/StoreCover.tsx`, id로 색 고정)
- 서버에 검색·정렬·매장별 메뉴 필터가 없어 매장·메뉴를 끝까지 받아 프론트에서 처리(`stores/loadCatalog.ts`, 각 100건 × 최대 10페이지). 매장이 상한을 넘으면 안내, 메뉴가 상한을 넘거나 실패하면 메뉴 정보·메뉴 검색·메뉴 기반 필터/정렬을 빼고 보여 줌(일부 메뉴로 만든 수치는 틀리므로)
- 순수 로직은 `stores/storeCatalog.ts`(테스트 `storeCatalog.test.ts`), 스타일 `styles/stores.css`(이 화면 청크에서만 로드)

### 사장님 승인제 (V17)
- 가입 화면에 역할 선택 없음 — 서버가 고객으로만 가입시킴 (`role: OWNER`는 400)
- 고객이 '내 정보'에서 상호로 신청 → 관리자 '사장님 승인' 화면에서 승인·거절(사유)
- 승인돼도 지금 Access Token은 `role=CUSTOMER` → '사장님 화면으로 전환' 버튼이 `refresh` 후 `/me`를 다시 받아 OWNER 메뉴로 바뀜
- 거절은 행 아래에 펼쳐지는 사유 입력 폼(필수·255자, "거절 확정"·"취소") — 예전 `window.prompt`는 브라우저가 대화상자를 막으면 창 없이 취소되어 "반응 없음"으로 보였음(2026-11-24). 검사 로직 `src/admin/ownerApplications.ts`. 거절에 성공하면 **거절됨 탭으로 자동 전환**(승인 대기에 남으면 빈 목록만 보여 처리 여부를 알 수 없었음, #98)
- 체험 관리자(데모 관리자)로 들어오면 목록 위에 "데모 회원의 신청만 보임" 안내 — 서버가 다른 회원 신청을 목록에서 빼기 때문(`docs/api.md` 배포 데모 체험)

## 연동 규칙 (docs/api.md "인증 토큰")
- Access Token은 메모리에만 — localStorage 금지. 새로고침 후 `POST /api/users/refresh`로 복구
- `login`·`refresh`·`logout`만 `credentials: 'include'`
- 재발급은 single-flight(탭 안: 진행 중 Promise 공유, 탭 사이: Web Locks) — 같은 Refresh Token 두 번 사용 = 재사용 감지로 로그인 전체 폐기
- 401 분기는 `code`로: `TOKEN_EXPIRED`만 재발급, 나머지는 토큰 삭제 → 로그인 화면
- Docker 이미지(`Dockerfile`·`nginx.conf`)는 compose의 `web` 프로필용: API 주소를 빈 값으로 빌드해 같은 출처로 부르고 Nginx가 앱으로 전달. 배포(Vercel)는 이 이미지를 쓰지 않음
- 결제는 주문별 `Idempotency-Key`를 sessionStorage에 두고 재시도 시 재사용, 성공하면 삭제
- 주문 생성도 `Idempotency-Key`를 보냄(V28, `cart/orderKey`): 내용(메뉴·수량·주소·요청사항)이 같으면 같은 키, 성공하면 삭제, 30분 지나면 새 키. 저장소에는 내용의 해시만 둠
  - 돌아온 주문이 이미 취소됐으면 고객이 취소하고 다시 주문한 것으로 보고 새 키로 한 번 더 보냄
  - 409 `ORDER_ALREADY_PAID`·`ORDER_ALREADY_CANCELLED`(다른 탭에서 이미 처리)도 키를 버리고 주문을 다시 불러옴. `PAYMENT_IN_PROGRESS`·503은 키를 유지(같은 키로 재시도해야 이중 결제가 안 됨)
- 오류 문구는 `code`로 정함(`api/errorMessages.ts`) — 서버 `message` 문구로 분기하지 않음. 코드 표는 `docs/api.md` 공통 사항 "주문·결제 오류 코드"
- 주문 주소는 우편번호·도로명·상세로 나눠 보냄(#77). 화면 표시는 기존 주문 호환을 위해 한 줄 `deliveryAddress`
- 장바구니 주소는 기본이 **체험용 주소**(`address/orderExtras.ts` `DEMO_ADDRESS`, 우편번호 00000) — 데모에 실제 집 주소가 저장되지 않도록. '주소 검색'을 고르면 실제 주소 경고와 함께 우편번호 검색
- 배달 요청사항(선택, 100자, V19): 자주 쓰는 문구 칩 + 직접 입력(`components/DeliveryRequestField.tsx`), 고객 주문 상세·사장님 홈 티켓·주문 관리에 `요청 · …`로 표시

## 실시간 주문 알림 (#76)
- 사장님 계정이면 `OwnerProvider`가 `GET /api/owner/order-events`(SSE)에 연결 — 어느 화면에 있든 새 주문 토스트가 뜸. 홈·주문 화면 제목 옆에 연결 상태 배지와 '알림 소리 켜기'
- `EventSource` 대신 **fetch 스트림**(`api/orderStream.ts`): EventSource는 헤더를 못 붙여 토큰을 URL에 넣어야 함(접근 로그·기록에 남음). fetch는 Bearer·401 `code` 분기·single-flight 재발급을 다른 API와 공유
- 연결 관리는 `owner/orderStreamController.ts`(React와 분리해 가짜 타이머로 테스트, `orderStreamController.test.ts`)

| 상황 | 동작 |
|---|---|
| 연결됨 | `실시간 연결됨` 배지. `order` 이벤트(새 주문·고객 취소·관리자 환불, 문구는 `owner/orderEventToast`) → 토스트 + 목록 다시 받기(0.4초 안에 여러 건이면 1번으로 모음) + 소리(켠 경우, 새 주문만) |
| 서버가 10분 만료로 종료 | 실패로 세지 않고 바로 재연결 → 목록 다시 받기(끊긴 사이 놓친 주문) |
| 연결 실패 | 1·2·5·10·30초 간격(±20%)으로 재연결. **연속 3번 실패하면 30초마다 주문 조회**(`30초마다 확인 중` 배지), 뒤에서 재연결 계속 → 붙으면 조회 중단 |
| 60초 동안 아무것도 안 옴(하트비트 25초) | 응답이 멈춘 연결(절전·네트워크 전환)로 보고 끊은 뒤 재연결 |
| 401(재발급 실패)·403·404 | 다시 해도 같은 결과 → 멈춤(`실시간 알림 꺼짐`), 401은 로그인 화면으로 |

- 이벤트 본문은 토스트 문구에만 쓰고, 화면 데이터는 항상 주문 목록 API 결과
- **알림 소리**: 브라우저 자동 재생 정책상 사용자가 클릭하기 전에는 소리를 낼 수 없음 → '알림 소리 켜기' 클릭 안에서 `AudioContext`를 만들고 resume(확인용으로 한 번 울림, 막히면 오류 토스트). 음원 파일 없이 Web Audio로 두 음 생성. 새로고침하면 다시 켜야 함(저장해도 클릭 전에는 소리가 안 나므로 저장하지 않음)

## 고객 주문 상태 자동 갱신 (2026-11-24)
- 사장님이 수락·배달완료해도 고객 화면은 새로고침 전까지 그대로였음 → 수락된(배달 중) 주문에 취소 버튼이 남음
- 주문 상세·주문 목록(고객)에서 **사장님이 바꿀 수 있는 상태(결제완료·수락)일 때만 10초마다 다시 조회**. 탭이 숨겨지면 건너뛰고 돌아오면 바로 조회
- SSE를 쓰지 않은 이유: `docs/architecture.md` 실시간 주문 알림 장 참고 (고객 구독 추가 시 연결 수·범위 증가)
- 취소 버튼은 주문요청·결제완료에서만(`isCancellable`). 갱신 전 눌러도 서버가 409 `ORDER_NOT_CANCELLABLE` → 화면을 다시 불러옴

## 사장님 주문 거절 (V27)
- 주문 관리(목록)와 주문 상세의 수락 대기 주문에 "거절" 버튼 → 사유를 고르는 폼(`pages/owner/RejectOrderForm`)이 펼쳐짐. 홈의 처리할 주문에는 수락만 있음
- 사유 목록은 서버(`GET /api/order-reject-reasons`)가 줌. 입력 검사는 `owner/rejectOrder.ts`
- 거절한 주문은 상태가 `ORDER_CANCELLED`라 `rejection`이 있는지로 구분: 고객 화면 "매장 거절" + 사유(`components/format`의 `orderLabel`), 사장님 화면 "거절" 칩
- 내 매장 화면의 "정보 수정"으로 이름·소개를 바꿈 (`PUT /api/stores/{id}`, V30). 저장하면 목록과 위쪽 매장 전환 버튼의 이름을 함께 다시 받고, 소개는 고객 매장 상세에 표시
- 폼을 쓰는 사이 고객이 취소했으면(409) 목록을 다시 받고 폼을 닫음

## 로그인 후 이동 (2026-11-24)
- 로그인 전에 막혔던 화면(`state.from`)이 **그 역할로 들어갈 수 있는 화면일 때만** 돌아감(`auth/postLoginPath.ts`, 규칙은 `App.tsx`의 `RequireRole`과 같게 유지). 아니면 역할 기본 화면(`ROLE_HOME`) — 고객 화면에서 로그아웃 뒤 관리자로 로그인하면 관리자 정산 화면
- 관리자 정산 화면 기본 날짜는 `GET /api/admin/settlements/latest-date`(정산이 있는 가장 최근 날짜), 없으면 어제

## 토스페이먼츠 결제 (#78, 테스트 모드)
- 주문 상세: `GET /api/payments/toss/config`가 `enabled`면 '토스페이먼츠로 결제 (테스트)', 아니면(키 없음·조회 실패) 기존 모의 '카드 결제'
- 버튼 → `checkout`(금액·주문번호는 서버가 정함) → `payments/tossSdk.ts`가 SDK v2(`js.tosspayments.com/v2/standard`)를 **누를 때 처음 한 번만** 불러 결제창을 엶(리다이렉트 방식). PC에서 창을 닫으면 이동 없이 SDK가 오류를 던지므로 주문 상세가 `sdkFailMessage`로 안내(오류가 아니라 일반 안내)
- 돌아오는 주소: `/payments/toss/success?order={주문 id}` / `/payments/toss/fail?order=` — 토스가 `orderId`(토스 주문번호)를 따로 붙여서 주문 id는 `order`
- 성공 화면(`pages/TossSuccessPage`): 서버 승인 요청, `Idempotency-Key` = 토스 주문번호 → 새로 고침해도 승인 한 번. 결과 불명(`PG_RESULT_UNKNOWN`·처리 중·네트워크)은 같은 요청을 1·2·4초 간격 자동 재시도(`payments/tossConfirm.ts`), 그래도 모르면 '다시 확인'만 — **결제창을 다시 여는 버튼은 두지 않음**(새 결제 = 이중 결제 위험)
- 클라이언트 키도 프론트 빌드 변수가 아니라 서버 API로 받음 → 키는 루트 `.env` 한 곳
- **가짜 결제창** (`pages/FakeTossCheckoutPage`, `/payments/fake-toss`, 화면 표기는 **"데모 결제 승인"** — 실제 토스 결제창으로 오해하지 않도록, 2026-11-24): 서버가 `TOSS_MODE=fake`면 config의 `mode: 'FAKE'` → 토스 SDK 대신 이 화면으로 이동. 시나리오 버튼(정상·카드 거절·응답 유실·PG 지연·금액 조작·창 닫기)으로 결과를 고르고, 실제 결제창과 같은 successUrl·failUrl 쿼리로 돌아감
- 결제 상태 `PARTIALLY_REFUNDED`('부분 환불'), 주문 상세에 누적 환불액 표시 (V21). 관리자 환불은 아래 "관리자 결제 화면"

## 소셜 로그인 (V22)
- 로그인·가입 화면 `components/SocialLoginButtons`(가입 화면은 `variant="signup"`으로 문구만 '시작하기', 동작은 같음 — 서버는 처음 로그인 = 고객 가입). 모양은 공급자 가이드 고정값(`base.css` `.btn--kakao` #FEE500·`.btn--google` 흰 바탕 + `components/SocialLogo` 인라인 SVG, 디자인 토큰 미사용), 카카오 먼저 표시: `GET /api/users/social/providers`로 받은 공급자만 버튼 표시(없으면 숨김), 클릭 시 서버 `/oauth2/authorization/{provider}`로 **페이지 전체 이동**
- 서버 콜백이 Refresh 쿠키만 심고 `/oauth/callback?result=login`으로 보냄 → 앱 시작 refresh(`AuthContext`)가 그대로 로그인을 복구 → `pages/OAuthCallbackPage`가 역할 첫 화면으로. 토큰은 URL에 없음
- `?error=CODE`는 `api/errorMessages.messageForCode`, 해석은 `api/social.parseOAuthCallback`(모르는 값은 일반 실패)
- 기존 계정 연결(내 정보 `SocialAccountsSection`): `POST .../link`를 **`credentials: 'include'`**로 호출해 연결 쿠키를 받은 뒤 `?mode=link`로 이동 → 돌아오면 `/me`에 안내. 관리자는 섹션을 숨김, 비밀번호 없는 회원의 마지막 계정은 해제 버튼 비활성
- 공급자 추가 시 프론트는 `api/social.ts`의 `SOCIAL_LABELS`에 이름만 추가

## 비밀번호 찾기·변경 (V23)
- 로그인 화면 "비밀번호를 잊으셨나요?" → `pages/PasswordResetPage`(`/password-reset`): 이메일 입력 → 가입 여부와 관계없이 같은 안내(서버도 항상 202)
- 메일 링크 `/password-reset#token=...` → 같은 화면이 새 비밀번호 단계로. 토큰은 `auth/useFragmentToken`(내부 `readFragmentToken`)으로 읽어 화면 상태에 두고, **화면이 붙은 뒤(useEffect) 주소창에서 지움**(`history.replaceState`, `history.state` 유지). 렌더 중에 지우면 React가 첫 렌더를 버리고 다시 그릴 때 토큰을 잃음(#98). `token=`이 있는데 형식이 깨졌으면 이메일 입력 위에 "링크가 올바르지 않아요" 안내, 만료·사용된 토큰은 서버 400 `PASSWORD_RESET_TOKEN_INVALID` 메시지 + 다시 요청 링크 — 조각(`#`)이라 서버 로그에도 남지 않음. 성공하면 모든 기기 로그아웃 → 로그인 화면
- 가입 화면 이메일(선택), 내 정보 `EmailSection`·`PasswordSection`: 비밀번호가 있으면 현재 비밀번호 입력, 소셜 전용 회원(`hasPassword: false`)은 "비밀번호 설정". 비밀번호 변경은 **`credentials: 'include'`**로 Refresh 쿠키를 보내 지금 기기 로그인만 남김
- 데모 계정(`me.demoAccount`, 관리자 포함)은 두 폼을 숨김 (서버도 403 `DEMO_ACCOUNT_PROTECTED`)

## 이메일 인증 (V24)
- 가입·내 정보 `EmailSection`의 이메일은 바로 바뀌지 않고 인증 메일 발송 → 내 정보에 `pendingEmail`('인증 대기'), 미인증 주소(`emailVerified: false`)는 '미인증' 표시
- 메일 링크 `/email-verification#token=...` → `pages/EmailVerificationPage`: 토큰은 비밀번호 재설정과 같은 `useFragmentToken`으로 읽고 주소창에서 지움, **'이메일 인증하기' 버튼을 눌러야** 호출(메일 검사기의 미리 열기로 토큰이 쓰이지 않도록). 로그인 없이 동작, 로그인 상태면 성공 후 `reloadMe`
- Vercel은 기존 `/(.*) → /index.html` rewrite로 처리 (vercel.json 변경 없음)

## 서버 깨우기 (무료 배포, 2026-11-23)
무료 호스팅(Render)은 유휴 시 서버를 재우고 다음 요청 때 다시 띄움(0.1 CPU 로컬 측정 최대 약 5분, `docs/operations.md` 9장)
- 앱 시작 시 `serverWake.ensureAwake()`(`api/serverWake.ts`, `api/client.ts`)가 공개 GET `/api/users/social/providers`로 서버 응답 확인. 2초 안에 응답하면 아무것도 표시하지 않음
- 늦거나 실패(연결 실패·502·503·504)하면 상단 배너 `서버를 깨우는 중`(`components/ServerWakeBanner`), 2·3·5·10초 간격으로 다시 확인, 6분이 지나면 `연결하지 못했어요` + 새로고침 버튼
- 확인 중에는 모든 API 요청(재발급 포함)이 끝날 때까지 기다렸다가 보냄 → 로그인 복구 요청이 게이트웨이 오류로 실패해 로그인이 풀리지 않도록
- 사용 중 서버가 잠들어 요청이 연결 실패·502·504를 받으면 깨우기 시작. **GET만** 깨어난 뒤 한 번 다시 보내고, 결제 등 그 밖의 요청은 서버 도착 여부를 알 수 없어 자동으로 다시 보내지 않음(오류 표시)
- 서버의 503(Redis 장애 등)은 깨우기 신호로 보지 않음 (확인 요청에서만 준비 안 됨으로 봄)

## 관리자 결제 화면
- `/admin/payments`: 상태별 목록과 환불. 행 아래 폼에서 부분 환불(금액·사유)이나 전액 환불을 고르고, 되돌릴 수 없어 확정 버튼에 금액을 표시
- 부분 환불은 `Idempotency-Key`를 보냄(`admin/refund.ts`). 응답을 받지 못해 같은 내용을 다시 누르면 같은 키, 금액이나 사유를 바꾸거나 성공한 뒤에는 새 키. 키는 화면이 들고 있어 새로 고치면 사라지지만, 그때는 목록에 환불된 금액이 보임
- 실패해도 서버에서는 처리됐을 수 있어 목록을 다시 읽음
- 체험 관리자도 쓸 수 있음(데모 매장 결제만)
- 1000px 이하에서는 표를 카드로 쌓음(`styles/admin.css`의 `.card-table`, 대사 화면의 불일치·확인 필요 결제 탭도 같은 스타일). 긴 문장이 들어가는 칸은 `card-table__text`로 줄바꿈해야 처리 버튼이 표 밖으로 밀리지 않음. 금액 이름은 `data-label`로 표시하므로 열을 추가하면 함께 적기

## 관리자 대사 화면 (V34)
- `/admin/reconciliation` 한 화면에 탭 3개: 불일치 · 확인 필요 결제(`?tab=attempts`) · 실행 기록(`?tab=runs`). 종류별 이름·안내 문장은 `admin/reconciliation.ts`
- 닫기는 처리 내용 필수, 결제·정산 금액을 바꾸지 않는다고 폼에 안내. 다시 확인은 결과에 따라 고객에게 취소될 수 있다고 목록 위에 안내
- 체험 관리자는 메뉴를 숨기고, 주소로 들어오면 API를 부르지 않고 안내만 표시(서버도 403)
- 화면 테스트 도구: 테스트가 끝난 뒤 늦게 나가는 요청이 진짜 `fetch`로 가지 않도록 막음(가끔 실패하던 `OrderDetailPage` 테스트의 원인)

## 조회·통계·공통코드 화면 (운영 관리 모듈)
- `/admin/lookup`·`/admin/statistics`·`/admin/codes`는 기존 서버가 아니라 별도 앱 `backoffice`(8092)를 부름. `VITE_BACKOFFICE_ENABLED=true`로 빌드했을 때만 메뉴·화면이 생김
- `/api/backoffice/*`는 항상 같은 출처로 호출(`request`의 `baseUrl: ''`) → 개발 서버(`vite.config.ts` proxy)나 배포 프록시가 전달. 배포에 추가할 때는 `vercel.json`에서 `/api/:path*`보다 **위에** rewrite를 둬야 함
- 통계의 기간은 서울 날짜 기준 오늘 포함 7·30·90일. 계산은 `admin/statistics.ts`, 차트는 라이브러리 없이 CSS 막대이고 같은 값을 표로도 볼 수 있음. 체험 관리자는 서버가 데모 매장만 집계
- 조회는 통합 검색과 처리 이력을 한 화면의 탭으로 묶음(휴대폰 하단 메뉴가 5개를 넘지 않도록). 탭·검색어는 주소(`?q=`, `?tab=history`)에 있어 뒤로 가기로 돌아옴. 서버가 가린 아이디는 "비공개", 처리자가 없는 환불은 V29 이전 기록일 수도 있어 "기록 없음·비공개"
- 공통코드에서 체험 관리자는 조회만(서버 403 `DEMO_ADMIN_SCOPE`) → 버튼을 숨기고 안내. 수정 충돌(409)이면 입력을 닫고 목록을 다시 받음

## 성능 기본값
| 항목 | 적용 |
|---|---|
| 코드 분할 | 화면별 `lazy` 청크(0.2~3 kB) + `vendor` 청크 분리 (라이브러리 캐시 유지) |
| 미리 받기 | 링크 hover·focus·touch 때 해당 화면 청크, 로그인 후 역할별 다음 화면을 idle 시간에, 계정 메뉴를 열 때 로그인 화면(로그아웃 직후 빈 화면 방지) |
| 로딩 표시 | 0.4초 안에 끝나면 표시 안 함 |
| 폰트 | Plus Jakarta Sans(latin 400·600·700·800) + Gothic A1(400·700·800, unicode-range 분할)을 `@fontsource`로 **직접 호스팅**(외부 요청 0). 한글 @font-face가 많아 폰트 CSS(gzip 69 kB)는 첫 렌더 뒤 동적 import → 렌더링을 막는 CSS는 앱 CSS(gzip 6.8 kB)뿐, 폰트 전까지는 시스템 폰트(`font-display: swap`) |
| 숫자 | 금액·개수는 `.num`(`tabular-nums`) |
| 애니메이션 | transform·opacity만, `prefers-reduced-motion`이면 끔 |
| 반응형 | 디자인 기준 1100·960·640px — 960 이하 하단 탭바, 640 이하 주문 표 → 카드·정산 전표 → 바텀 시트. 넓은 표는 표 상자 안에서만 가로 스크롤 |
| 색·간격 | `tokens.css` 변수만 참조 (CSS에서 직접 색 지정 금지) |

빌드(2026-11-21, 디자인 적용 후): 초기 JS `index` 26.9 kB(gzip 9.2) + `vendor` 260.7 kB(gzip 82.9), 앱 CSS 31.5 kB(gzip 6.8), 폰트 CSS 188 kB(gzip 69.0, 지연 로드). 사장님 화면 청크 5~12 kB

## CI
`.github/workflows/frontend.yml` — `frontend/**`가 바뀐 main 대상 PR·push에서만 `npm ci` → `npm test` → `npm run build`. 백엔드(`ci.yml`)는 `src/**`·gradle 파일이 바뀔 때만

## 남은 할 일
- 화면 전환(View Transitions) 검토, 알림 배지 주기 조회 여부 결정 (새 주문은 #76 실시간 알림으로 처리)
- 실제 백엔드 데이터로 사장님 화면 수동 확인 — 로컬 더미 데이터 준비됨(2026-11-21, `fc110847` 매장 4·5, 상세는 루트 `CLAUDE.md`)

## 알려진 제약
- 실시간 알림은 서버 단일 인스턴스 기준(`docs/architecture.md` 실시간 주문 알림 장). Kafka가 멈추면 알림이 오지 않는데 연결은 살아 있어 `실시간 연결됨`으로 보임 — 수동 새로고침 필요
- 주문 목록 API는 최신 주문이 위(주문 시각 내림차순, #98) — 사장님 화면은 매장 주문을 100건씩 상한 5,000건까지 받아(넘으면 화면에 안내) `owner/derive.compareNewestFirst`로 같은 기준 정렬, 홈 처리 대기열만 오래 기다린 순으로 뒤집음. 상한을 넘으면 오래된 주문부터 빠짐. 주문이 많아지면 백엔드에 기간(`from`) 필터 필요 — 오늘 집계·14일 매출도 서버 집계 API가 있으면 더 정확·가벼움
- 사장님 정산 화면은 선택 매장 + 최근 7·14·30일만 (이전 화면의 상태·임의 기간·전체 매장 조회는 디자인에서 빠짐, API는 그대로 지원)
- 메뉴 API에 매장 필터가 없어 매장 상세는 전체 메뉴를 페이지로 받아 거름 → 메뉴가 많아지면 `GET /api/menus?storeId=` 추가 필요 (백엔드)
- 매장 목록의 검색·정렬도 프론트 처리(최대 매장·메뉴 각 1,000건) → 커지면 서버 검색·정렬(`GET /api/stores?q=&sort=`)과 매장별 메뉴 요약(메뉴 수·최저가)을 응답에 포함 필요. 음식 카테고리 필터·대표 이미지·영업 상태는 매장 컬럼 추가(새 마이그레이션)가 먼저 필요
- 주소 검색 스크립트에는 쿼리 파라미터를 붙이지 않음 — 현재 카카오 스크립트는 파라미터(예전 가이드의 `?autoload=false` 포함)가 있으면 "허용되지 않는 파라미터" 오류를 띄움. 전역 이름은 `kakao.Postcode`(`daum`은 별칭)
- 주소 검색은 외부 스크립트(`t1.kakaocdn.net`)에 의존 — 못 불러오면(차단·오프라인·10초 초과) 우편번호·도로명 직접 입력으로 전환. 검색 창은 화면 안(embed)에 띄워 팝업 차단 영향 없음
- 사장님 메뉴 수정·삭제, 관리자 수수료율·재집계 화면은 아직 없음 (API는 `endpoints.ts`에 일부만)
