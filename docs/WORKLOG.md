# 작업 기록 (WORKLOG)

날짜별 작업 기록. 필요한 부분만 Grep으로 찾아 읽는다. 앞으로 할 일은 [로드맵](roadmap.md)에 있다.

- 최신 상태(2026-12-28): `main` = `3e0aac3`(PR #110), 배포됨, 마지막 Flyway V35
- 기록 속 "미커밋"·"PR 전"·"다음"·"남음"은 **작성한 날의 상태**다. 현재 상태가 아니다
- 순서: 11-22 ~ 11-24 배포 기록 → 12-28부터 거꾸로 12-24까지 → 11-22 이전 기록 → 12-23 eGovFrame·#98 기록

- 2026-11-22: CLAUDE.md 작업 기록을 이 파일로 분리. **배포 A안 결정**(Oracle Always Free VM + compose + Caddy, 프론트 Vercel) — 상세 `docs/roadmap.md` 배포 장. 사용자가 이슈·브랜치 생성 후 저장소 쪽 준비 시작 예정
- 2026-11-22 배포 #86(`feat/86-deploy-oracle-vercel`, 미커밋): `deploy/`(compose.prod.yml·Caddyfile·.env.prod.example), `frontend/vercel.json`(API_DOMAIN 자리표시자)·`.env.production`(같은 출처), `social.redirect-base-url`(SOCIAL_REDIRECT_BASE_URL), 프론트 `VITE_STREAM_BASE_URL`·상대 API 주소 지원, `docs/operations.md` 8장. 다음: 사용자 VM·Vercel 작업 → 배포 후 확인(8-7)
  - 전체 테스트 108클래스 949건 통과(Docker 켠 뒤), 프론트 70건·빌드 통과. PR 본문 전달(`Closes #86`, 대상 develop). 포트폴리오 문서(Claude Docs) 갱신: 테스트 949건, 한계 "배포 없음" → "배포 준비 단계(Oracle VM + Vercel, 실제 배포 전)". 배포가 실제로 끝나면 이 문서에 데모 주소를 넣고 한계 문구를 고칠 것
  - `vercel.json`의 `API_DOMAIN` 자리표시자는 VM 공인 IP를 받은 뒤 교체(sslip.io), VM 절차는 대화에서 단계별로 안내함(operations.md 8-2·8-3과 같음)
- 2026-11-23 **배포 방향 전환**: #86 머지(PR #87) 후 Oracle A1 용량 부족이 계속돼 월 $0·카드 없는 무료 구성으로 변경 — Render Free(백엔드) + Neon Free(PG 18) + Upstash Free(Redis) + Vercel, Kafka 제외. 조사·비교·측정은 `docs/operations.md` 9장(8장 Oracle 구성은 A1 확보 시용으로 유지)
  - 구현(미커밋, develop 위): `prod-free` 프로필(`application-prod-free.yml`, `prod,prod-free`로 사용), `event.OutboxSender`(Kafka/Direct) 분리, `ProdProfileGuard` direct 모드 Kafka 주소 면제, Dockerfile 주석(JVM 옵션은 `JAVA_TOOL_OPTIONS`), 프론트 서버 깨우기(`api/serverWake.ts`·`ServerWakeBanner`)
  - 로컬 측정(512MB·0.1 CPU): prod-free 재기동 300초, 메모리 약 320MB. AppCDS는 Render 실측 후 결정(9-4). 다음: 사용자 커밋 → Neon·Upstash·Render·Vercel 생성 → 9-5 확인
- 2026-11-23 **#90 무료 배포 마무리 + 비밀번호 찾기·변경** (브랜치 `chore/90-deployment-demo-data`, 미커밋)
  - 배포 화면 확인: Render는 UP이지만 소셜 키 없음(providers `[]`), main의 `vercel.json`이 `API_DOMAIN` 자리표시자, Neon은 빈 DB, 브랜치 미리보기 주소는 Vercel Authentication
  - 저장소: `vercel.json` Render 주소, `.env.example`(메일·데모 변수), V23(`users.email`, `password_reset_tokens`, `PASSWORD_CHANGED`),
    `PasswordResetService`·`UserService.changePassword/changeEmail`, `mail` 패키지(none·log·brevo), `DemoDataSeeder`(`demo-data.*`), `ProdProfileGuard` 메일 검사,
    프론트 `/password-reset`·로그인 "비밀번호를 잊으셨나요?"·가입 이메일·내 정보 이메일/비밀번호 폼. 문서 `docs/operations.md` 9-2·9-6·9-7, api·architecture·database·erd
  - 사용자 할 일: 커밋·main 반영 → Render 환경변수(소셜·`MAIL_*`·`BREVO_API_KEY`·`PASSWORD_RESET_URL`·`DEMO_*`) → Brevo 발신 주소 인증 → Vercel `VITE_DEMO_ACCOUNTS`·프로덕션 도메인 → 카카오·구글 Redirect URI → 9-5 확인
- 2026-11-23 **이메일 소유권 인증** (같은 브랜치, 미커밋) — V24(`users.email_verified_at`, `email_verification_tokens`)
  - `EmailVerificationService`: 가입·내 정보의 이메일은 인증 링크(`/email-verification#token=`, 24시간·1회·해시 저장)를 열어야 `users.email`로 확정, 대기 주소는 선점 불가
  - 비밀번호 찾기는 인증된 주소만(미인증도 같은 202). V23 기존 주소는 미인증 → 같은 주소 재입력으로 인증. 1분 재요청 간격 429, 발송 꺼짐 503
  - `POST /api/users/email-verification/confirm`(permitAll), `MyInfoResponse.emailVerified·pendingEmail`, 프론트 `EmailVerificationPage`(버튼으로 인증)
  - **Render 추가 환경변수: `EMAIL_VERIFICATION_URL=https://{프론트}/email-verification`** (`MAIL_SENDER=brevo`면 prod 점검 필수)
  - 테스트: 백엔드 113클래스 985건, 프론트 81건·빌드 통과
- 2026-11-23 **배포 데모 데이터 미노출 확인**: #91 머지 후에도 Neon이 빈 상태 — 원인은 Render에 `DEMO_*` 미설정(`DEMO_DATA_ENABLED` 기본 false, 코드 문제 아님)
  - `.env.example`·`.env` 끝에 데모 데이터·메일(Brevo) 변수 블록 추가(모두 주석, `.env`에는 생성한 데모 비밀번호 기록). 문서 `docs/operations.md` 9-6, README 환경변수 표
  - 사용자 할 일: Render `DEMO_DATA_ENABLED=true`·`DEMO_PASSWORD`·`DEMO_ADMIN_PASSWORD` → 재배포 → 로그 `데모 데이터 생성 완료` → Vercel `VITE_DEMO_ACCOUNTS` 재배포

- 2026-11-24 **배포 데모 핫픽스** (main 위, 미커밋 — 사용자 브라우저 점검 결과 반영)
  - 2-1 첫 결제 503: Upstash 첫 연결(DNS·TCP·TLS·인증)이 1초 명령 타임아웃을 넘긴 것으로 판단(코드 경로 기준, Render 로그로 확정 필요) → `prod-free` Redis 연결 3초·명령 2초, `config.RedisWarmup`(prod, 기동 직후 연결). 결제 전 단계 503이라 중복·불일치 없음
  - 2-2 시드 주문 시각: `created_at`이 Auditing 저장 시각(지금)이라 결제·배달보다 늦었음 → 시드만 SQL로 결제 2분 전으로. **배포 DB는 재배포 후 "데모 데이터 초기화" 1번 필요**
  - 2-3 고객 주문 상태: 결제완료·수락 상태일 때 10초 폴링(`usePolling`, 숨김 탭 제외), 취소는 서버 409가 최종
  - 2-4 장바구니 회원별 localStorage(`cart:v1:{id}`) / 2-5 `GET /api/admin/settlements/latest-date` / 2-6 로그인 후 역할에 맞는 이전 화면만(`postLoginPath`)
  - 2-7 공개 데모 계정 소셜 연결·사장님 전환 신청 403 `DEMO_ACCOUNT_PROTECTED`(화면도 숨김) / 2-8 사장님 주문을 선택 매장 API(`/api/stores/{id}/orders`)로
  - 2-9 가짜 PG 화면 "데모 결제 승인" 표기 / 2-10 알림 문구에서 Kafka 제거 / 2-11 데모 403 메시지를 완성 문장으로(`"관리을(를)"` 제거)
  - 3-1 조사(코드 변경 없음): 관리자 API는 **부분 환불·전액 환불(`/api/admin/payments/{id}/refunds`·`/refund`), 수수료율(`PUT·DELETE /api/admin/stores/{id}/fee-rate`), 재집계(`POST /api/admin/settlements/reaggregate`·`GET .../aggregation-failures`)는 있고 프론트 미연결**. **관리자 결제 목록 API는 없음**(환불할 결제 id를 화면에서 찾을 방법이 없음) → 후속 이슈 후보
  - 3-2 조사: Actuator는 Render에서만(`/actuator/health`만 공개, 상세 숨김). Vercel은 `/api`·`/oauth2`·`/login/oauth2`만 프록시 → `/actuator/*`는 SPA 200(의도). 프록시 불필요
  - 4-1 일반 회원(`google_m4rn7rf5vc`) 사장님 전환 신청이 관리자 목록에 없음: 저장 실패가 아니라 데모 관리자 목록 필터(`DemoAdminScope`, 데모 회원만) — 배포 DB에는 일반 관리자가 없어 체험 관리자로만 봤기 때문. 동작은 유지하고 화면에 안내 문구 추가. 저장 확인은 Neon에서 `owner_applications` JOIN `users` 조회
  - 4-2 거절 `window.prompt` → 행 아래 사유 입력 폼(필수·255자, 거절 확정·취소). 기본 사유 경로는 원래 없음(DTO·엔티티·DB CHECK 모두 필수)
  - **배포 브라우저 확인 목록** (#95·#96 재배포 후, Vercel 주소 기준)
    - 0 준비: Render 로그 `Redis 연결 예열 완료`·`데모 기본 데이터 생성 완료`·`데모 정산 생성 완료` → 관리자 체험 → 정산 관리 "데모 데이터 초기화" 1번
    - A 공통: `/api/stores` 200, `/api/users/social/providers` = `["kakao","google"]`, `/owner/orders` 새로고침 404 아님, 로그인 후 새로고침 유지, 절전 후 첫 접속 깨우기 배너
    - B 로그인: 체험하기 3개(고객·사장님은 아이디·비밀번호 채움, 관리자는 바로 로그인), 로그인 후 역할 맞는 화면만(다른 역할 이전 화면 X), 카카오·구글 로그인
    - C 고객: 데모 주문 시각 순서(주문 → 결제 → 배달), 장바구니 회원별 분리(고객 담기 → 로그아웃 → 다른 회원 빈 장바구니), 주문 → 데모 결제 승인(첫 결제 503 없음) → 결제완료 화면이 10초 안에 상태 갱신, 내 정보에 소셜 연결·사장님 전환 신청 숨김
    - D 사장님: 매장 선택마다 그 매장 주문만, 다른 브라우저에서 결제 → SSE 토스트(문구에 Kafka 없음), 수락·배달 완료 → 고객 화면 반영
    - E 관리자: 정산 기본 날짜 = 최신 정산일, 확정·지급, 전환 신청 체험 관리자 안내 문구, 데모 떡집 승인, 거절 사유 폼(빈 값 막힘·255자·취소·확정 후 거절됨 탭), 초기화 1분 제한
    - F 데모 보호: 데모 계정 비밀번호·이메일 변경·소셜 연결·전환 신청 403 메시지가 완성 문장
    - #98 비밀번호 재설정 링크가 이메일 입력 화면으로 열림: 원인은 `useState` 초기값 안의 `replaceState` — 동시 렌더가 다시 시작되면 두 번째 계산이 빈 주소를 읽음. `auth/useFragmentToken`(렌더는 읽기만, 지우기는 useEffect·`history.state` 유지)으로 재설정·이메일 인증 공통화, 깨진 링크 안내 추가. 비밀번호 찾기·이메일 인증·소셜 결과 화면 앱 헤더 중복 제거(`routes/layoutPaths`). 프론트 103건·빌드 통과. 남은 확인: 재배포 후 실제 메일 → 새 비밀번호 → 로그인. Brevo 발신 도메인 인증·스팸 분류는 별도 운영 작업
    - #98 추가: ① 전환 신청 거절 성공 → 거절됨 탭 자동 전환(#97에는 없었음 → 그 전 Vercel 배포에도 없음). 브랜치를 `origin/main`(#97 `371504b`)으로 빨리 감기 후 반영 ② 장바구니 판매 종료 확인(`cart/cartValidation`, `GET /api/menus/{id}` 404·매장 불일치) + 빼기 버튼·주문 버튼 막음 — 초기화 시점에 서버가 브라우저 장바구니를 지울 수 없어 화면에서 확인 ③ 신청 시각 2시간 차이: 시간대 버그 아님 — `DemoDataSeeder.seedHistory`가 "데모 떡집" 신청을 시드 시각 `now.minusHours(2)`로 넣음(의도: 대기 중인 신청처럼). 서버 `Clock` Asia/Seoul·JVM 기본 시간대 고정·`hibernate.jdbc.time_zone` 미지정(timestamp without time zone에 KST 벽시계 그대로)·API는 오프셋 없는 `LocalDateTime`·프론트 `formatDateTime`은 문자열 자르기만(변환 없음) → 겹치는 변환 없음. 실제 회원 신청은 `LocalDateTime.now(clock)`. 프론트 114건·빌드 통과
    - #98 추가 ④ 주문 목록 최신순(주문 시각 내림차순, 같으면 id 내림차순 — `OrderRepository.NEWEST_FIRST`): 고객 `/api/orders`(OFFSET·keyset)·매장 `/api/stores/{id}/orders`. keyset은 API 그대로(`afterId`), 서버가 커서 주문의 `created_at`을 읽어 이어 읽음(없는 id 400). **V25** 인덱스 `(user_id, created_at, id)`·`(store_id, created_at, id)`로 V12 교체. 프론트 사장님 정렬 `compareNewestFirst`(홈 대기열은 오래 기다린 순 유지). 측정(EXPLAIN·k6)은 안 함 — `docs/performance.md` 12장. 백엔드 관련 클래스 통과, 프론트 116건
    - #98 다음: 로컬 브라우저 확인(`docs/local-verification.md` 11-3, 로컬 앱 8091·프론트 5173, 로컬 DB V25 적용됨) → 커밋·머지 → 재배포(Neon V25) → 데모 데이터 초기화 → 11-4 배포 확인
    - G 일반 회원: 소셜 가입 회원 전환 신청 저장(Neon `owner_applications` 조회), 가입 이메일 인증 메일 → 인증 → 비밀번호 찾기(네트워크 오류 없이 안내) → 메일(스팸함 포함) → 재설정 → 새 비밀번호 로그인

- 2026-12-28 **실제 토스 거래로 일 대사 확인** (로컬 8091, V34 jar, 코드 변경 없음)
  - 02:00에는 PC가 꺼져 있어 16:08 기동 직후 자동 실행됨: 12-27분 2건, 승인 9,500원·취소 6,500원이 내부 기록과 일치, 불일치 0건(약 2.5초)
  - 정산도 확인: 샘플매장 성수점 12-27 정산 판매 5,000원·환불 2,000원, 정산액 2,850원(판매 4,750원 - 환불 1,900원). 01:10 집계를 놓쳐 이번 기동에만 `SETTLEMENT_SCHEDULER_RUN_ON_STARTUP=true`로 채움
  - 기동 직후 정산 대사가 집계보다 약 0.1초 먼저 끝나 `SETTLEMENT_MISSING` 1건이 열렸다가, 집계 뒤 다시 대사하니 자동 해결됨(무료 배포에서도 생길 수 있는 순서)
  - README·`docs/settlement-policy.md` 11장·`docs/local-verification.md` 13장·`docs/roadmap.md`에 반영 (PR #109)
- 2026-12-28 **장애 알림 실제 Slack 수신 확인** (로컬, 코드 변경 없음)
  - `[critical] AppDown`(16:16쯤)·`[해결] AppDown`(16:17쯤) 수신, 발송 2건·실패 0건. 옛 버전 `app` 컨테이너는 켜지 않고, 해결은 응답만 하는 임시 컨테이너로 확인
  - 웹훅은 `.env`의 `SLACK_WEBHOOK_URL` 값을 그 실행에만 넘김. 계속 쓰려면 `ALERTMANAGER_SLACK_WEBHOOK_URL`을 따로 넣어야 함. 확인 뒤 Prometheus·Alertmanager는 꺼 둠(`app`이 꺼져 있으면 1시간마다 다시 울림)
- 2026-12-28 **장애 실험 재실행** (`main` `29d77c6`, 코드 변경 없음): 결제 160건, 토스 청구와 앱 기록 3,084,000원 일치, 어긋남 0건. 12-24 결과와의 비교는 `docs/payment-chaos.md` 3장
- 2026-12-28 **로그아웃 직후 빈 화면·비밀번호 찾기 헤더 수정** (프론트만)
  - 로그아웃하면 화면 전체가 약 0.37초 비던 문제(12-27에는 재현하지 못함, 이번에는 프레임 단위로 기록해 확인). 로그인 화면을 로그아웃 뒤에 받기 시작했고, 미리 받아도 `React.lazy`가 첫 렌더에서 대기 화면으로 빠져 React가 약 300ms 유지했음
  - 수정: 계정 메뉴를 열 때 로그인 화면을 미리 받고, `routes/pages`가 이미 받은 화면을 바로 넘김(미리 받는 모든 화면에 적용). 빌드 결과물로 고객 2번·사장님 1번 재측정해 빈 프레임 0
  - 비밀번호 찾기 헤더: 로그인 상태면 "내 정보로", 로그인 복구 중에는 비워 둠
  - 테스트 4건 추가(수정을 빼면 3건 실패 확인, 나머지 1건은 비로그인 동작 유지 확인), 프론트 35파일 182건·빌드 통과
  - PR #109 `main` 머지·배포됨(`29d77c6`). 배포 확인(12-28): 체험 관리자·고객 로그아웃에서 빈 프레임 0, 헤더는 로그인 상태 "내 정보로"·로그아웃 상태 "로그인", 결제 화면(폭 754px) 환불 버튼 12개 모두 화면 안. 휴대폰 폭과 대사 화면은 배포에서 확인하지 못함(로컬만)
- 2026-12-27 **README 정리** (로드맵 4단계, 브랜치 `docs/readme-cleanup` 커밋 `5ea082b`·`98c9ee1`, PR #109): 검증 범위 표(가짜 토스·실제 테스트 키·배포)와 미확인 목록, keyset 수치의 측정 시점(V25 전), 조리·배달·거절 상태, 테스트 건수, 체험 주소. 토스 키 발급 안내는 `.env.example`·`docs/api.md`도 수정. 화면 캡처 5장 교체·추가(임시 DB + 헤드리스 Chrome). 토스 일 대사·Slack 결과는 12-28 반영
  - 대사 화면 "닫기" 버튼 수정: 정산 불일치 표가 1,322px라 본문 폭(최대 1,198px)을 넘어, 창을 넓혀도 버튼이 보이지 않았음. 긴 문장 칸을 줄바꿈하고, 결제 화면의 카드 배치를 `.card-table`로 함께 쓰며 기준을 800px에서 1000px로 올림. 임시 DB에서 360 ~ 1920px 폭으로 불일치(확인 필요·자동 해결·처리 완료)·확인 필요 결제·결제 화면 모두 버튼이 보이고 가로 넘침 없음을 확인, 화면에서 닫기도 동작. 프론트 33파일 178건·빌드 통과. 대사 화면 캡처 추가
  - 다음(12-28 완료, 위 기록): 12-28 02:00 이후 12-27분 토스 일 대사(기대값 승인 9,500원·취소 6,500원·불일치 0건)와 샘플매장 성수점 정산(판매 5,000원·환불 2,000원) 확인. 12-27 22:08 조회에서는 둘 다 실행 전. 결과를 README·`docs/settlement-policy.md` 11장·`docs/local-verification.md` 13장에 반영한 뒤 PR
- 2026-12-27 **관리자 결제 목록·환불 화면** (로드맵 3단계, V35, PR #107 `main` 머지·배포됨 `036b12e`)
  - `GET /api/admin/payments`(상태 필터, 최근순), 화면 `/admin/payments`(부분·전액 환불). 체험 관리자는 데모 매장만(SQL 조건)
  - 부분 환불 `Idempotency-Key`(V35 `payment_refunds.idempotency_key`): 응답을 못 받고 다시 눌러도 1건. 같은 키 동시 5건 → 환불 1건 테스트
  - 장바구니 합계에서 판매 종료 메뉴 제외
  - 로그아웃 직후 빈 화면은 재현되지 않음. 로그아웃 요청이 실패하면 안내 없이 화면이 그대로 남는 버그를 찾아 수정(로그인 화면으로 이동 + 서버에 알리지 못했다고 안내)
  - 검증: 백엔드 131클래스 1,161건, 프론트 33파일 178건·빌드. 임시 DB + 브라우저로 부분 환불·전액 환불·로그아웃, API로 재전송(`Idempotent-Replayed`)·422 확인. 토스 결제의 환불은 화면에서 확인하지 않음(API는 #530으로 확인)
  - 배포 확인(12-27): `main` CI 통과, Vercel·Render 새 버전. 체험 관리자로 목록 조회, 데모 치킨 결제 #116(주문 #124, 18,000원)을 1,000원 부분 환불 → "부분 환불", 새로 고친 뒤에도 환불 1,000원·남은 금액 17,000원. 멱등 키를 저장하는 환불이 성공했으므로 V35도 적용됨. 이 환불은 배포 데모 데이터에 남아 있음
  - 좁은 화면에서 환불 버튼이 표 오른쪽에 가려지던 문제 수정(PR #108 `main` 머지·배포됨 `950209a`, 배포 화면 확인): 800px 이하에서는 결제 1건을 카드로 쌓음. 브라우저에서 320 ~ 900px 폭 확인
  - 발견(미수정): 빈 DB에 데모 데이터를 처음 만들 때 정산 대사가 동시에 돌면 불일치 오류 로그가 남을 수 있음. 정산이 다 만들어진 뒤 대사를 다시 돌리면 자동 해결됨(임시 DB에서 확인)
- 2026-12-27 **실제 토스 테스트 키 확인** (로컬 8091, 새 버전 jar, 체험 상점 API 개별 연동 키. 코드 변경 없음)
  - #529(4,500원): 승인 → 완료 화면 새로 고침(결제·승인 시도 각 1건 유지) → 주문 취소. 토스 결제 조회 `CANCELED`·잔액 0원, 취소 요청 `DONE`(약 1.4초)
  - #530(5,000원): 승인 전 금액을 100원으로 바꾼 승인 요청 400 `PAYMENT_AMOUNT_MISMATCH`(기록 없음, API로 확인) → 승인 → 배달 완료 → 부분 환불 2,000원. 토스 `PARTIAL_CANCELED`·잔액 3,000원, 한도 초과 환불 4,000원은 400
  - 거래 조회(`GET /v1/transactions`)가 테스트 키로 동작: 위 4건이 `DONE`·`CANCELED`·`PARTIAL_CANCELED`로 나옴(취소 금액은 양수). 일 대사 실행은 12-28 02:00 이후 확인
  - 발견한 버그(같은 날 수정): 결제창을 닫으면 "네트워크 오류" 안내. SDK가 실패 주소로 보내지 않고 `requestPayment`에서 오류를 던지는데 `userMessage`가 `ApiError`가 아닌 오류를 모두 네트워크 오류로 바꿈. 가짜 결제창은 실패 주소로 이동해서 드러나지 않았음
    - 수정: `payments/tossConfirm.sdkFailMessage`가 SDK 오류를 안내 문구로 바꾸고, 주문 상세에 머문 채 "결제를 취소했습니다. 결제되지 않았습니다." 표시(다시 결제 가능). 화면 테스트 3건 추가, 프론트 29파일 167건·빌드 통과, 실제 결제창(#521)으로 확인
  - 로컬 compose DB에 V26 ~ V34 적용됨. 이전 버전 `app` 컨테이너는 멈춰 둠(V25 이미지라 다시 켜지 말 것)
- 2026-12-27 **정산 보충 배포 확인** (PR #105, `main` = `5ac2fe5`, 사용자가 붙여 준 Render 로그로 확인)
  - 12-26 19:09 새 버전 기동 직후 보충 집계 실행, 12-23 정산 1건 생성(`created=1`). 12-27 두 번의 기동에서는 `skipped=1`로 중복 생성 없음, 실패 0건
  - 정산 대사: 12-26 19:08(교체 전 인스턴스)의 불일치 1건이 12-27 02:27 대사에서 0건이 됨. 로그에 종류는 없지만 보충 전후 시점으로 보아 12-23 정산 누락으로 추정
  - 12-27 01:45 Redis 예열이 한 번 실패(10.6초)했으나 약 1초 뒤 분산 락을 얻어 집계는 정상 실행
  - 기동 115 ~ 144초(4회), 요청이 없으면 약 15분 뒤 절전. 로컬 측정(300초)보다 짧음
  - 부분 환불 버그 영향 조회(Neon, 사용자가 실행): 후보 0건 → 현재 배포 DB에 영향받은 정산 없음, 보정 불필요
- 2026-12-26 **무료 배포 일 정산 집계 보충** (브랜치 `fix/settlement-startup-catch-up`, PR #105, 마이그레이션 없음)
  - 원인: 01:10 cron에만 집계가 있는데 Render가 절전(12-25 로그: 마지막 요청 15분 뒤 종료, 기동 후 집계 기록 없음. 01:10 시점의 로그는 직접 보지 못함)
  - 수정: `scheduler.SettlementStartupCatchUp`이 기동 직후 같은 집계를 한 번 실행(`settlement.scheduler.run-on-startup`, `prod-free`만 `true`), `RedisWarmup` 뒤에 실행
  - 불안정한 테스트 수정: `Redis_응답이_타임아웃되면_집계하지_않는다`가 변경 전 코드에서도 3회 중 2회 실패. 1초짜리 `CLIENT PAUSE`는 명령을 보내는 데만 0.3~0.5초가 걸려 먼저 풀릴 수 있음 → `RedisTestSupport`가 컨테이너를 일시 정지하고 테스트가 직접 풀도록 변경
  - 테스트: 백엔드 130클래스 1,152건 모두 통과, Redis 장애 테스트 3개 클래스(25건) 5회 반복 통과
  - 배포 후 확인: Render 로그 `일 정산 자동 집계 종료`, 12-23 정산 생성. 12-23은 12-30까지 집계가 돌아야 7일 범위 안
- 2026-12-25 **주석 정리·결제 코드 간소화 머지·배포** (PR #104, `main` = `74f99c8`, 마이그레이션 없음)
  - 백엔드·테스트·`backoffice`·프론트 주석 정리. 코드 변경은 `src/main`의 11개 파일뿐이고 API·동작은 그대로. 일부 로그 문구가 바뀜
  - CI: PR·`main` 모두 통과(CI·Backoffice·Frontend의 build·image). Vercel 배포 완료, Render 헬스 체크 `UP`. Render가 `74f99c8`로 바뀌었는지는 응답으로 구분할 수 없어 미확인(대시보드 Events에서 확인)
  - 배포 브라우저 확인(고객 체험 계정, 데모 치킨 후라이드치킨 18,000원): #128 주문 → 모의 결제 → 취소, 결제 내역 "결제 취소"까지 정상. 주문 #128은 취소 상태로 남아 있음. 배포는 모의 결제라 이번에 고친 토스 코드는 자동 테스트로만 확인됨
- 2026-12-24 **결제 복구·대사 고도화 머지·배포** (이슈 #102 · PR #103, `main` = `f20cb7b`, 브랜치 이름은 `feat/payment-recovery` → `feat/102-payment-recovery`)
  - CI: PR·`main` 모두 통과(CI·Backoffice·Frontend·Monitoring). Render·Vercel 새 버전 확인(대사 API가 데모 관리자에게 403 `DEMO_ADMIN_SCOPE`), 전환 중 헬스 체크가 잠깐 `OUT_OF_SERVICE`였다가 `UP`
  - 배포 브라우저 확인(고객 체험 계정, 데모 치킨 콜라 2,500원): #127 주문 → 모의 결제 → 취소, 결제 내역 "결제 취소"까지 정상. (2026-12-25 정정: 처음에 "가짜 PG 결제"로 적었으나, 배포에는 토스 키가 없고 `ProdProfileGuard`가 가짜 PG를 막으므로 모의 결제로 판단. 모의 결제는 `payment_attempts`·`pg_cancel_requests`를 남기지 않아 V32의 배포 동작은 확인된 것이 아님.) V33·V34는 새 버전이 기동한 것으로 판단(Render 로그·DB로 직접 보지는 않음). 주문 #127은 취소 상태로 남아 있음
  - 발견: #124를 12-23에 배달 완료했는데 데모 관리자에게 보이는 최근 정산일이 11-23 → 01:10에 서버가 절전이라 일 정산 집계가 안 돈 것으로 추정(Render 로그 확인 필요, `docs/operations.md` 9-5)
  - 남음: 토스 승인·자동 복구·PG 취소의 배포 확인(Render에 토스 테스트 키 필요), Neon에서 부분 환불 버그의 영향을 받은 정산이 있는지(`docs/settlement-policy.md` 12장 SQL), Render 로그의 정산 집계·정산 대사 실행 기록
- 2026-12-24 **결제 메트릭·Alertmanager·장애 실험·README** (브랜치 `feat/payment-recovery`, 마이그레이션 없음, 커밋 `f1ee023`)
  - 메트릭 `pg.requests`(`pg.MeteredTossPaymentsClient`)·`payment.confirm`, 알림 규칙 5개 추가(총 19개)와 규칙 테스트, Alertmanager → Slack, CI `monitoring.yml`
  - 장애 실험 `perf/chaos/` — 결제 160건 금액 일치. 실험에서 토스를 기다리는 동안 DB 커넥션을 쥐는 문제 발견·수정(승인은 open-in-view 제외, 취소는 `PgCancelDispatcher`). 상세 `docs/payment-chaos.md`
  - 테스트: 전체 129클래스 1,148건 통과 (`backoffice` 43건·프론트 164건은 코드 변경이 없어 3주차 결과)
  - 남음: 실제 Slack 채널 수신, 실제 토스 테스트 키 확인(`docs/local-verification.md` 13·15장)
- 2026-12-24 **정산 대사·관리자 대사 화면** (브랜치 `feat/payment-recovery`, V34, 커밋 `2769f42`)
  - 버그 수정: 정산 집계 전에 부분 환불된 결제의 판매가 정산에서 빠지던 문제(V21부터, `PaymentRepository` 상태 조건). 이미 만들어진 정산은 고치지 않음 → 영향받은 날짜 찾는 SQL은 `docs/settlement-policy.md` 12장
  - `SettlementReconciliationService`(원장으로 다시 계산해 비교), 불일치 닫기, 확인 필요 결제 다시 확인·닫기, 화면 `/admin/reconciliation`
  - 다음: 결제 메트릭·Alertmanager·장애 실험·README
- 2026-12-24 **토스 일 대사** (브랜치 `feat/payment-recovery`, V33, 커밋 `0ef2232`)
  - `ReconciliationService`(목록으로 찾고 결제 조회로 확정, 고치지 않음), 관리자 API 3개, 알림 규칙 2개. 상세 `docs/settlement-policy.md` 11장
  - 토스 문서에 거래 조회의 취소 금액 부호·상태·정렬·테스트 키 지원 여부가 없음 → 의존하지 않게 구현, 실제 테스트 키 확인은 아직(`docs/local-verification.md` 13장)
  - 다음: 정산 합계 대사·관리자 화면(불일치, `NEEDS_REVIEW`)
- 2026-12-24 **결과를 모르는 승인 자동 복구** (브랜치 `feat/payment-recovery`, V32, 커밋 `8c72b74`)
  - `payment_attempts`를 토스 승인 전에 저장, `PaymentRecoveryProcessor`가 조회로 결론(기록 / 보상 취소 / 거절 / 운영자 확인). 상세 `docs/architecture.md` 토스페이먼츠 장
  - 가짜 PG도 승인하지 않은 결제를 30분 뒤 `EXPIRED`로 처리, 데모 데이터 초기화에 `payment_attempts` 삭제 추가
  - 테스트: 전체 123클래스 1108건 통과. 브라우저·실제 토스 테스트 키 확인은 아직(`docs/local-verification.md` 12장)
  - 다음: 토스 일 대사 → 정산 대사·관리자 화면 → 메트릭·Alertmanager

## 진행 상황 (#78 머지 완료(PR #82) / 소셜 로그인 + 포트폴리오 보강 커밋 완료(`60e0136`)·푸시·PR 전 — 브랜치 `feat/79-social-login`, 2026-11-22)
- 완료: 매장·메뉴·주문, 결제(수수료), 일 정산 집계·확정·지급, 취소·환불·이월(#30), 매장별 수수료율(#32),
  사장님 일 정산 기록 조회(#34), CI·개발 환경(#37), 관측성·API 문서화(#38),
  정산 감사 이력·집계 실패 기록·누락분 재집계(#39 — 기존 정산은 재계산하지 않음, `docs/settlement-policy.md` 10장)
- 목록 API 성능(#40): 페이징(`dto.PageQuery`, 본문은 배열 + `X-Has-Next` 헤더, id 오름차순), N+1 제거, V12 인덱스, k6(`perf/`).
  새 목록 API도 같은 방식 (`docs/performance.md`)
- Redis 결제 멱등성·스케줄러 분산 락(#41): `Idempotency-Key` 헤더(선택) → `service.PaymentIdempotencyService`, 락 → `lock.RedisDistributedLock`.
  Redis 장애 시 키 있는 결제 503, 스케줄러는 실행 건너뜀. compose `redis` 127.0.0.1:6380 (호스트 6379는 다른 프로젝트 → 건드리지 않음)
- Kafka Transactional Outbox·알림(#42, V13·V14): `event.OutboxEventRecorder`(MANDATORY) → `outbox_events` → `event.OutboxPublisher`(SKIP LOCKED, 백오프, FAILED)
  → `delivery-events` → `NotificationService`(`consumed_events` 멱등성) → `notifications`, 실패는 `delivery-events-dlt`.
  DB 결제 멱등성 기록(`payment_idempotency_keys`), FAILED 재발행(`/api/admin/outbox-events`), 알림 발송(`event.NotificationDispatcher`, 기본 로그)·
  내 알림 조회, 보관 기간 정리(`maintenance.RetentionCleaner`), 메트릭 + `monitoring/alerts.yml` (`docs/architecture.md` Redis·Kafka 장)
  - compose `kafka` 127.0.0.1:9094. test 프로필은 Kafka·알림 발송·정리 주기 끔 → Kafka 테스트만 `KafkaTestcontainersConfiguration`으로 켬
  - 멱등성 키를 쓰는 통합 테스트는 `payment_idempotency_keys`를 payments보다 먼저 삭제
- DLT 재처리·카운터(#52): CLI `event.DltReprocessRunner`(`dlt-reprocess` 프로필, `server.port: -1`) → `event.DltReprocessor`,
  `outbox.dlt.records`는 DLT 전송 성공 후 증가 (`docs/kafka-outbox.md` 7장)
- 결제 단건 조회(#53): `GET /api/payments/{id}` (CUSTOMER 본인만, 타인 403·없음 404)
- 주문 목록 keyset·운영 프로필·DB 타임아웃(#54): `GET /api/orders?afterId=&size=` (`dto.KeysetQuery`, 헤더 `X-Next-After-Id`),
  `prod` 프로필(`config.ProdProfileGuard`, 관리 포트 8081), hikari 풀·`lock_timeout`·`statement_timeout` → 503 (`docs/operations.md`)
  - 통합 테스트에서 prod를 켤 때는 `@ActiveProfiles({"test","prod"})` + 필수 환경변수 더미 값 (`ProdProfileIntegrationTest`)
  - 오래 걸리는 마이그레이션은 파일 안에서 `SET LOCAL statement_timeout = 0`
- 가맹점 정산 내역 조회(#59, 머지 완료): `GET /api/settlements?storeId=&status=&from=&to=&page=&size=`
  (`controller.SettlementController` → `OwnerSettlementService.getMySettlements`, `dto.MySettlementResponse`)
  - 본인 매장 id를 먼저 정한 뒤 `store_id IN (...)` + Specification(선택 조건은 값 있을 때만), id 오름차순 페이징
  - 인덱스 추가 없음(V15 미사용) — 근거는 `docs/database.md` settlements 장 (EXPLAIN 실측 아님)
- CORS·로컬 수동 검증(#61, 머지 완료): `SecurityConfig.corsConfigurationSource()` + `config.CorsProperties`
  (`CORS_ALLOWED_ORIGINS`, 와일드카드·경로 금지, credentials 끔, local·dev 기본 5173·3000, prod 필수 → `ProdProfileGuard`).
  Preflight는 `CorsFilter`가 인증 전에 처리(OPTIONS permitAll 없음). 근거 `docs/operations.md` 7장, 수동 결과 `docs/local-verification.md` 2-2·2-3·2-5·3장 재검증·4장
  - `ProdProfileGuard`를 빈 → `EnvironmentPostProcessor`(`META-INF/spring.factories`)로 변경: 빈 생성 전 검사라 DB_URL 누락 시에도 빠진 변수 목록이 나옴 (`ProdProfileGuardStartupTest`)
- 주문 단건·내 결제 목록·내 정보(#62, 머지 완료):
  `GET /api/orders/{id}`(`dto.OrderDetailResponse` = 주문 + `payment`(결제 전 null), CUSTOMER 본인·OWNER 본인 매장, ADMIN 403, fetch join → 쿼리 3번),
  `GET /api/payments?page=&size=`(`PaymentService.getMyPayments`, `findAllByOrderUserId`), `GET /api/users/me` → `dto.MyInfoResponse`(DB 기준 role, OWNER `storeIds`, 그 외 `[]`)
  - 인덱스 추가 없음(V15 미사용) — 근거 `docs/performance.md` 10장 (EXPLAIN 실측 아님)
- 알림 읽음·Refresh Token(#63, V15·V16, develop 머지 완료 — PR #66):
  - 알림: `notifications.read_at`, `PATCH /api/notifications/{id}/read`(본인만, 멱등 204, 타인 403·없음 404), `GET /api/notifications/unread-count`.
    `read_at`은 엔티티에서 `insertable·updatable=false` + 조건부 UPDATE(`markReadIfUnread`) — 발송기의 전체 컬럼 UPDATE와 서로 덮어쓰지 않도록
  - 인증: `refresh_tokens`(해시만, `family_id`), `service.AuthTokenService`, `POST /api/users/refresh`·`/logout`(permitAll, 쿠키로 인증),
    HttpOnly 쿠키 `refresh_token`(Path=/api/users, SameSite·Secure는 `auth.refresh-token.*`) → CORS `allowCredentials=true`로 변경(#61 설계 변경)
    재사용 시 계열 전체 폐기(엄격), 동시 재발급은 `FOR UPDATE`로 1건만 성공. 401 본문 `code`(`exception.ErrorCode`) 추가 — 근거 `docs/architecture.md` 인증 장
  - 사용자 결정(2026-11-20): 저장소 DB / 전달 HttpOnly 쿠키 / 재사용 엄격 / 401 구분은 `code` 필드
  - 통합 테스트에서 로그인 API를 쓰면 `refresh_tokens`를 users보다 먼저 삭제
  - V16 후속 처리(2026-11-20, 사용자 결정): Access 15분(`jwt.expiration-ms`, 즉시 차단은 안 함 — DB·Redis 확인 대안은 `docs/architecture.md` 인증 장),
    계열 절대 만료 30일(`family_expires_at`, `absolute-ttl`), 만료 후 7일 지난 토큰 정리(`RetentionCleaner`, `retention.refresh-tokens`)
- 모니터링 확인(#67, 머지 완료 PR #72): 대시보드 18패널·4행(알림 상태 `ALERTS` 표·Outbox·Kafka·알림·Redis·스케줄러),
  규칙 4개 firing 실측(`docs/local-verification.md` 5장). 발견·수정: 락 초과 카운터 기동 시 0 등록(`DistributedLock.OVERRUN_METRIC`),
  lag 규칙 `records_lag_max`(NaN) → `records_lag`, HTTP 503 패널은 누적값(처음 생기는 시계열은 `increase()`가 첫 1건을 놓침)
- k6 쓰기 경로 부하 테스트(#68, 머지 완료 PR #73): `perf/k6/order-payment.js`(SCENARIO=load|idempotency),
  `perf/compose.perf.yml`(compose 앱 → `delivery_perf` DB), k6는 Docker 이미지로 compose 네트워크 안에서 실행(호스트 k6 없음). 결과 `docs/performance.md` 11장
  - 상한 약 300 흐름/s = 노트북 CPU(풀 20도 동일), 멱등성 동시 50건 × 20회 중복 0, 키 비용 결제당 약 10ms
  - 별도 이슈 후보(미등록): Outbox 발행 상한 약 92건/s(batch 100 + fixed-delay 1s) < 결제 속도, 발행 쿼리가 PUBLISHED를 PK 순서로 걸러냄
- Kafka 알림 Slack 발송(#69, 머지 완료 PR #74): `event.SlackNotificationSender`(JDK HttpClient, 연결 2s·응답 3s),
  `notification.sender`=log(기본)|slack, `SLACK_WEBHOOK_URL`(기본값 없음, prod는 `ProdProfileGuard`가 slack일 때만 필수). 실패는 `SlackSendException` → 기존 재시도·FAILED.
  문구는 notification id·이벤트 종류만(운영 채널 1곳 데모). URL은 예외 메시지·toString·로그에 넣지 않음. 실제 Slack 수신 확인 완료(2026-11-20, `docs/local-verification.md` 2-6 1~5단계 통과)
- 사장님 실시간 주문 알림(#76, 머지 완료 PR #80, 2026-11-21): `GET /api/owner/order-events`(SSE, OWNER, 선택 `storeId`)
  - `NotificationService.handle`이 사장님 알림(결제 완료·환불) 저장 시 `event.OwnerOrderNotified` 발행 → 커밋 후 `event.OwnerOrderStreamRegistry`(메모리, 전용 전송 스레드·대기열, 하트비트 25s, 사용자당 5연결, 10분 만료, `SmartLifecycle`로 graceful shutdown 전 정리)
  - **open-in-view 함정**: SSE 응답 동안 커넥션 점유 → `spring.jpa.open-in-view=false` + `config.OpenEntityManagerInViewConfig`(SSE 경로만 제외하고 재등록). REQUIRES_NEW로는 안 됨(테스트로 확인)
  - 오류 응답 Content-Type JSON 고정(`GlobalExceptionHandler.jsonError`) — `Accept: text/event-stream`의 403·404가 500이 되던 문제. `DispatcherType.ASYNC` permitAll
  - 프론트: fetch 스트림(`api/orderStream.ts`, 토큰을 URL에 넣지 않음) + `owner/orderStreamController.ts`(백오프 재연결, 연속 3회 실패 → 30초 폴링, 60초 무응답 감지) + 토스트·'알림 소리 켜기'(Web Audio)
  - 다중 인스턴스는 Redis Pub/Sub 후속(문서만). compose(Kafka 경유) 실제 확인 완료 — 결제 → SSE 2.3초, SSE 유지 중 hikari 활성 0 (`docs/local-verification.md` 6장). 브라우저 확인은 아직
  - 하트비트 빈은 `config.OwnerStreamConfig`(BackgroundTaskConfig에 두면 `NotificationSenderConfigTest` 단독 컨텍스트가 깨짐)
  - compose 앱은 이번 확인 때 `NOTIFICATION_SENDER=log`로 재생성됨(`.env`는 slack 그대로)
- 주소·결제 예외 처리(#77, 머지 완료 PR #81, V18·V19): `entity.DeliveryAddress`(@Embeddable, 생성 시 검증 → `InvalidAddressException` 400 `INVALID_ADDRESS`),
  요청은 `zipCode`·`roadAddress`·`detailAddress`(한 줄 `deliveryAddress` 요청은 안 받음), `orders.delivery_address`는 한 줄 주소로 계속 채움(기존 주문은 세 컬럼 NULL, 백필 안 함)
  - 오류 코드: `ErrorCode`에 주문·결제 코드 추가, `Invalid(Order|Payment)StatusException`에 code(기본 `INVALID_*_STATUS`). 표는 `docs/api.md` 공통 사항
  - 프론트: `components/AddressFields`(다음 우편번호 embed, `t1.kakaocdn.net`, 실패 시 직접 입력), `address/validateAddress`, `api/errorMessages`(code별 문구 — `ErrorMessage`·토스트)
  - 랜딩(`/`, `pages/LandingPage` + `landing/*` + `styles/landing.css`, 고객·사장님 공식 홈페이지): 비로그인만 표시, 로그인 시 역할별 이동. 매장 목록은 `/stores`(고객 첫 화면도). 애니메이션 라이브러리 없이 IntersectionObserver + CSS. 상세 `frontend/README.md` 랜딩 절
  - 고객 매장 목록(`/stores`) 개선: 카드·검색(매장+메뉴)·필터·정렬·상태 화면, 모두 프론트 처리(서버 API 변경 없음). 카테고리·이미지·영업 상태는 API에 없어 미표시. 상세 `frontend/README.md` 고객 매장 목록 절
  - 체험용 주소·배달 요청사항(V19): 장바구니 기본은 체험용 주소 `(00000) 체험용 주소 (실제 배달되지 않음)`(데모에 실제 집 주소가 저장되지 않도록, 프론트만), `orders.delivery_request varchar(100)`(선택, Order 생성자에서 검증 → 400 `INVALID_DELIVERY_REQUEST`), 고객 주문 상세·사장님 홈 티켓·주문 관리에 표시
  - 로컬 compose 앱(8091)은 V17 이미지라 새 주문 형식을 모름 → 다시 빌드해야 실제 주문 가능(빌드 시 로컬 DB에 V18·V19 적용)
  - 테스트용 주소는 `TestAddresses.seoul()`. 브라우저 확인은 아직(`docs/local-verification.md` 7-2)
- 토스페이먼츠 테스트 모드(#78, 브랜치 `feat/78-toss-payments`, 미커밋·PR 본문 작성 완료, V20·V21 — 이슈 본문의 V19는 이미 사용돼 V20): 상세 `docs/api.md` 토스페이먼츠 결제 장, 구조 `docs/architecture.md` 토스페이먼츠 장
  - `GET /api/payments/toss/config`·`POST .../checkout`(저장 없음, `order-{id}-{난수16}`)·`POST .../confirm`(`PaymentIdempotencyService.confirmToss` → `TossPaymentService`, @Transactional 없음)
  - 승인: 금액·주문번호·주문 상태를 토스 호출 **전에** 확인, 토스 멱등 키 `confirm-{paymentKey}`, `payments.pg_payment_key` UNIQUE, 결과 불명 → 조회 → 그래도 모르면 503 `PG_RESULT_UNKNOWN`(취소 안 함), 승인 후 기록 불가(주문 취소 등) → 보상 취소
  - 취소: 주문 취소·관리자 환불이 `PgCancelService.requestCancel`(MANDATORY)로 `pg_cancel_requests` 기록 → 커밋 후 `PgCancelProcessor` 1회 + 주기 재시도(`config.TossPaymentsConfig`, test 프로필은 끔). 멱등 키는 시도마다 다름(오류 응답도 재전송되므로), 중복 환불은 전액 취소 + `ALREADY_CANCELED_PAYMENT`=DONE
  - 키는 `TOSS_CLIENT_KEY`·`TOSS_SECRET_KEY`(.env만, `test_` 키만 허용, 둘 다 없으면 꺼짐 → 모의 결제). 모의 결제 `POST /api/payments`는 그대로
  - 통합 테스트에서 토스 결제를 만들면 `pg_cancel_requests`를 payments보다 먼저 삭제. 토스 클라이언트는 `@MockitoBean`
  - 실제 결제창 확인은 아직(`docs/local-verification.md` 8-2)
  - 같은 브랜치 추가(2026-11-21, 사용자 요청): **부분 환불(V21)** — `payment_refunds`(결제 1 : 환불 N, 주문-결제 1:1은 유지), `POST /api/admin/payments/{id}/refunds`, 수수료는 `PaymentFee.refundPortion`(누적 기준 반올림), 정산 차감 단위 = 환불 1건(`settlement_refunds.payment_refund_id` UNIQUE, 기존 전액 환불 백필), 토스 부분 취소는 `balance_after`로 재시도 전 잔액 확인 + 같은 결제 순서대로. 사용자 결정: 금액 지정 / 수수료 비율 / 환불 기록만 1:N
    - 통합 테스트에서 환불을 만들면 `settlement_refunds` → `payment_refunds` → payments 순서로 삭제
  - **가짜 PG 모드** `TOSS_MODE=fake`(`pg.FakeTossPaymentsClient` + `FakeTossCheckoutController` + 프론트 `/payments/fake-toss`): 토스 미접속 시연·장애 재현(응답 유실·PG 지연 등), prod 기동 불가(`ProdProfileGuard`). `TossPaymentsClient`는 인터페이스(real = `TossPaymentsHttpClient`)
  - **compose Redis 503 5초 원인 해결**: Netty DNS 조회(Docker DNS NXDOMAIN 약 4초)가 connect-timeout 밖 → `config.RedisClientConfig`로 DNS 질의 상한 1초, 실측 1.02~1.04초
  - V20은 미적용 상태에서 `pg_cancel_requests` 정의를 고침(같은 브랜치·미커밋). 로컬 compose 앱은 V21 이미지 + `TOSS_MODE=fake`로 재생성(8091), 로컬 DB V21 적용, 측정용 주문 517~521 남음
- 소셜 로그인(#79, 브랜치 `feat/79-social-login`, V22, 커밋 `60e0136`): 상세 `docs/architecture.md` 소셜 로그인 장, API `docs/api.md` 소셜 로그인 절
  - 사용자 결정(2026-11-21): 기존 회원은 로그인 후 직접 연결(이메일 매칭 없음) / 성공 시 Refresh 쿠키만 → 프론트 `/oauth/callback`에서 refresh
  - `social` 패키지: `SocialProvider`(확장 지점, 카카오 OAuth2 `id`·구글 OIDC `sub`), 시작 기록은 세션 대신 서명 쿠키(`CookieAuthorizationRequestRepository`, Lax·10분), 연결 의사는 `social_link` 쿠키(연결 API가 발급, 5분, `?mode=link`)
  - 키 `KAKAO_*`·`GOOGLE_*`(.env, 둘 다 없으면 꺼짐 → 404·버튼 숨김), `SOCIAL_FRONTEND_CALLBACK_URL`(prod는 키 있으면 필수). 관리자 연결 403, 비밀번호 없는 회원의 마지막 계정 해제 409
  - 통합 테스트에서 소셜 회원을 만들면 `social_accounts`를 users보다 먼저 삭제. 공급자 통신은 `OAuth2AccessTokenResponseClient`·`OAuth2UserService` 테스트 빈으로 대체(`SocialLoginIntegrationTest`)
  - 실제 공급자 확인(2026-11-21): 키 `.env` 설정 완료, compose 앱 V22 재빌드(8091), 사장님 `fc110847`에 구글·카카오 연결 통과(`social_accounts` 2행) — **이 테스트 데이터는 남겨 둠(사용자 요청)**. 나머지 시나리오는 `docs/local-verification.md` 9-3
  - 프론트 후속(같은 브랜치): 가입 화면에도 소셜 버튼(`variant="signup"`), 공급자 가이드 모양(`.btn--kakao`·`.btn--google` + `components/SocialLogo`), 카카오 먼저
- 포트폴리오 보강(2026-11-22, 같은 브랜치, 사용자 요청): README 상단 "핵심 요약" 표·회원 행에 소셜 로그인 한 줄(사례로는 안 넣음),
  EXPLAIN ANALYZE 실측(`delivery_perf`) → `docs/performance.md` 10장·`docs/database.md` settlements 장. **발견**: 내 결제 목록은 결제 많은 고객의 뒤쪽 페이지에서 custom plan이 결제 전체 Seq Scan(약 50ms, generic 5.9ms) → 코드 변경 없이 후속 후보(README 후속 개선), 정산 조회는 판단 유지(최대 6.2ms)
  면접 대비는 Claude Docs `Spring-Delivery-mini 이력서·포트폴리오`(https://claude.ai/artifact/C1wUY49pTnSuVZPSybJG8F) 끝에 "다른 방법을 고르지 않은 이유"·"수치를 물으면" 추가
  - 스크린샷(2026-11-22, 사용자 촬영, `docs/images/` 6장 — `grafana (1).png`는 `grafana-outbox.png`로 이름 변경): README "화면" 절(4장 표 + Grafana), GIF는 아직. 촬영 중 발견한 고객 주문 상세 '배달완료 -' 표시는 배달 시각 있을 때만으로 수정
  - **배포는 Vercel로 결정(사용자, 2026-11-22), 별도 작업**: Vercel은 프론트(정적 Vite)만 — 백엔드(Spring·PostgreSQL·Redis·Kafka)는 다른 곳 필요. 다른 도메인이면 Refresh 쿠키 `SameSite=None`+Secure, `CORS_ALLOWED_ORIGINS`, 소셜 콜백·콘솔 Redirect URI, SPA 새로고침용 rewrite(`vercel.json`) 확인
- 검증 기준: 전체 테스트 108개 클래스 946건 통과(2026-11-21, 소셜 로그인 포함) + 프론트 `npm test` 70건·`npm run build`(2026-11-21)
- 포트폴리오: README "문제 해결 사례" 7건 + "핵심 요약"·"화면"(2026-11-22, 미커밋). 이력서·면접 질문은 Claude Docs `Spring-Delivery-mini 이력서·포트폴리오`(https://claude.ai/artifact/C1wUY49pTnSuVZPSybJG8F) — 2026-11-22 갱신: 사례 5~7, 테스트 108/946, 소셜·토스·SSE·화면, 한계(재결제·SSE 단일 인스턴스·결제 목록·배포 없음), "다른 방법을 고르지 않은 이유"·"수치를 물으면". 기능이 바뀌면 이 문서도 같이 갱신

## 지난 작업 목록 — 프론트엔드 연동 전 백엔드 (모두 완료, 2026-11-18 이슈 초안 작성 → 사용자가 직접 등록, 번호 받으면 아래에 기입)
1. ~~CORS 설정~~ #61
2. ~~주문 단건 조회~~ #62
3. ~~내 결제 목록 조회~~ #62
4. ~~알림 읽음 처리~~ #63 (V15)
5. ~~내 정보 조회 개선~~ #62 (`MyInfoResponse`)
6. ~~토큰 만료 대응~~ #63 Refresh Token (V15·V16)
7. ~~로컬 수동 확인~~ 완료(2026-11-18, `docs/local-verification.md` 각 절 검증 결과). 발견한 `ProdProfileGuard` 실행 순서 문제는 #61에서 수정
- **남은 작업 (2026-11-20 이슈 등록, 견적 `docs/roadmap.md`, 합계 약 15~20일)**: 순서대로
  #67 모니터링 확인(1~1.5일) → #68 k6 쓰기 경로(2~3일) → #69 Kafka 알림 Slack 발송(1.5~2일) → #70 프론트엔드(10~14일)
- 프론트엔드 (#70, 머지 완료 PR #75): React 19+TS+Vite 7+Router 7. **디자인 적용 완료(2026-11-21)** — 점주 콘솔 V3
  (claude.ai 디자인 캔버스 https://claude.ai/artifact/JuqJVeGSKzRNPuGMXM98tF: 로그인·홈·주문·정산 + 디자인 시스템).
  구조·디자인과 다른 점·성능 기본값·알려진 제약은 `frontend/README.md`. 테스트 `npm test`(19건), 빌드 `npm run build`
  - 사장님 화면: `/owner`(홈) · `/owner/orders` · `/owner/settlements` · `/owner/stores`(매장·메뉴), 공통 상태 `owner/OwnerContext`
  - 주문 목록 API가 id 오름차순뿐이라 사장님 화면은 전체 주문을 keyset으로 끝까지 받음(상한 5,000) → 백엔드 후보: 최신순·기간 필터, 오늘 집계 API
  - 백엔드 후보: `GET /api/menus?storeId=` (지금은 매장 상세에서 전체 메뉴를 받아 거름)
  - 고객·관리자 화면은 디자인이 없어 구조 유지 + 공통 클래스만 디자인 시스템 모양. 관리자 거절 사유는 아직 `window.prompt`
  - 테스트 계정 버튼은 `VITE_DEMO_ACCOUNTS`(역할:아이디:비밀번호) 있을 때만 — 로컬 `frontend/.env`에 OWNER·ADMIN 설정
  - 더미 데이터(2026-11-21, 로컬 `delivery` DB): `fc110847` 매장 4 `샘플매장 성수점`(이름은 SQL로 변경)·매장 5 `샘플매장 판교점`, 메뉴 10개,
    고객 `demo70c1`·`demo70c2`(password123), 지난 30일 주문 467건(SQL 삽입, 수수료 0.05) + 정산 60건(재집계 API → D-1·D-2 PENDING, D-3·D-4 CONFIRMED, 나머지 PAID — 지급 시각은 모두 실행 시점),
    오늘 주문 18건(API 흐름: 배달완료·취소·배달 중·수락 대기·결제 전, 주문 시각만 SQL로 11:10~ 분산). 브라우저 화면 확인은 아직
  - 사장님 승인제(V17, 2026-11-21 사용자 결정): 가입은 CUSTOMER만(`role` 선택값, OWNER·ADMIN 400) → `POST /api/owner-applications` →
    관리자 `PATCH /api/admin/owner-applications/{id}/approve|reject` → 승인 시 같은 트랜잭션에서 `User.promoteToOwner()`.
    `owner_applications` 부분 유니크(대기 1건), 신청 행 `FOR UPDATE`, 진행 중 주문 있으면 신청·승인 409. 기존 OWNER 계정은 그대로.
    재발급 전 Access는 CUSTOMER라 사장님 API 403 → 프론트 '사장님 화면으로 전환'이 refresh + `/me`. 근거 `docs/api.md` 사장님 전환 신청
    - 통합 테스트에서 신청을 만들면 `owner_applications`를 users보다 먼저 삭제
  - CI 경로 분리(2026-11-21): `ci.yml`은 `src/**`·gradle 파일만, `frontend.yml`은 `frontend/**`만 (트리거 브랜치는 main 그대로)
  - 연동 규칙은 `docs/api.md` 공통 사항·"인증 토큰" 절이 기준: Access는 메모리 보관 + Bearer, `login`·`refresh`·`logout`만 `credentials: 'include'`,
    앱 시작 시 refresh 1회, 401은 `code`로 분기(`TOKEN_EXPIRED`만 재발급), 재발급은 single-flight(중복 재발급 = 재사용 감지 → 로그인 전체 폐기)
  - 로컬: 프론트 5173(CORS 기본 허용) → API `http://localhost:8090`
- **다음 세션 시작점 (2026-11-22 갱신)**: #76·#77·#78 머지 완료(PR #80·#81·#82). 브랜치 `feat/79-social-login`에 소셜 로그인(V22) + 포트폴리오 보강(README·실측·스크린샷·프론트 소셜 버튼·주문 상세 표시 수정)을 **사용자가 커밋 완료(`60e0136`, develop보다 1커밋 앞, 원격 브랜치 없음)**. 마무리 확인(2026-11-22): 백엔드 108클래스 946건·프론트 70건·빌드 통과, `.env`류 커밋 제외 확인. PR 본문은 작성해 전달함(파일은 사용자 요청으로 삭제 — 필요하면 다시 작성, #82와 같은 구성, `Closes #79`).
  **대기 중**: 사용자의 푸시·develop PR(develop 대상 PR은 CI가 안 돎 — 트리거가 main뿐), 마무리로 develop → main PR 권장(`origin/main`은 #58에 멈춰 있음, 그때 CI 전체 실행), 실제 소셜 로그인 남은 시나리오(9-3 — 구글·카카오 연결은 통과), 사장님 실시간 알림 GIF(`docs/images/owner-realtime.gif` → README "화면" 맨 위), `customer-order-detail.png` 재촬영(수정 전 '배달완료 -' 문구가 찍혀 있음), Vercel 배포(별도 작업, `docs/roadmap.md` 마지막 장), `.env`의 `APP_PORT`를 8091로 바꿀지(지금 8080 → 그대로 `docker compose up`하면 포트 충돌로 앱이 Created에 멈춤).
  소셜 로그인 후속 후보: ~~소셜 전용 회원 비밀번호 설정~~(V23), 회원 합치기(필요 시). 새 작업은 사용자 지시 대기.
  #78 이전 기록: 수동 확인(8-2 실제 토스 결제창, 8-3 가짜 결제창 브라우저)은 아직.
  남은 #78 후속: 관리자 부분 환불 화면(지금은 API만), 토스 대사(미기록 승인 찾기), 고객 화면 환불 진행 상태 표시.
  로컬: compose 앱 `APP_PORT=8091`(V22 이미지, `TOSS_MODE=fake`·`NOTIFICATION_SENDER=log` — 셸에서 `$env:APP_PORT='8091'; $env:TOSS_MODE='fake'; $env:NOTIFICATION_SENDER='log'` 후 `docker compose --profile monitoring up -d app`), 로컬 DB V22, 프론트 `frontend/.env` → 8091(테스트 계정 버튼 3개), Grafana http://localhost:3000/d/delivery-app/delivery-app. 소셜 키는 `.env`에 설정됨(콘솔 Redirect URI는 8091).
  확인용 계정: 관리자 `adm6118974`, 승인된 사장님 `fc110847`(매장 4), 고객 `demo70c1`, 비밀번호 모두 password123. 측정용 주문 517~521(519는 가짜 PG로 결제됨), 스크린샷용 주문 522~(가짜 PG). **로컬 테스트 데이터·계정은 지우지 않음(사용자 요청, 2026-11-21)** — `fc110847`에 구글·카카오 연결됨. 사용자 판단 대기: CI 트리거에 develop 추가 여부
- (2026-11-20 기록) #59·#61·#62·#63 develop 머지 완료 → 프론트엔드 연동 전 백엔드 목록 완료.
  남은 작업 이슈 #67~#70 등록·`docs/roadmap.md` 작성. #67~#70 모두 머지 완료(PR #72·#73·#74·#75)
  - **#69 실제 Slack 수신 확인 완료(2026-11-20)**: `docs/local-verification.md` 2-6 1~5단계 통과·기록. 루트 `.env`는 `NOTIFICATION_SENDER=slack` 상태(되돌릴지는 사용자 판단).
    호스트 8090도 다른 프로젝트(mock-bank)가 사용 → compose 앱은 `APP_PORT=8091`. 다음은 #70
  - V15 후속 3건은 V16에서 처리. 남은 것: 로그아웃 후 Access 최대 15분 유효(즉시 차단 필요 시 요청마다 DB 확인), 다른 사이트 배포 시 SameSite=None
  - 별도 등록 대기(#61에서 발견): ① ~~compose 앱에서 Redis 중단 시 키 있는 결제 503이 약 5초~~ 원인 확인·해결(#78 브랜치, DNS 조회)
    ② CORS 거부 403 본문이 공통 오류 형식 아님(영향 낮음)
  - 로컬 상태: Docker Desktop 재시작 후 compose db·redis·kafka·app·prometheus·grafana 모두 실행 중(2026-11-19), 검증용 주문·결제·알림 데이터가 로컬 DB에 남아 있음
    (#61 검증 회원 `own61*`·`cus61*`·`adm61*`(ADMIN), 비밀번호 password123, 매장 2·주문 12~24 — #67에서 주문 22~24·DLT 테스트 메시지 키 967 추가). db 컨테이너는 #61에서 재생성(볼륨 유지).
    #68 측정 전용 DB `delivery_perf`(같은 db 컨테이너, seed 30만 + 결제 약 5.4만)가 남아 있음 — 앱은 원래 `delivery`로 되돌려 둠.
    호스트 8080은 다른 프로젝트(logistics-msa)가 사용 → 로컬 실행은 `SERVER_PORT=8090`, compose는 `APP_PORT=8090`

## 지난 후속 목록 (2026-11-21 ~ 11-24, 지금 목록은 로드맵)
- **다음 작업 4건 (2026-11-21 사용자 결정, 견적·상태 `docs/roadmap.md` 마지막 장)**: 순서대로, 각각 별도 이슈·브랜치 (#76·#77·#78, 4번은 이슈 번호 미정)
  1. 사장님 실시간 주문 알림 **#76** (머지 완료 PR #80)(1.5~2일): 기존 `PAYMENT_COMPLETED` 사장님 알림 저장 → SSE로 접속 중인 사장님에게 전달, 프론트 주문 갱신·토스트·소리(자동 재생 정책 → '알림 소리 켜기'), 재연결·폴링 대체
  2. 주소·결제 예외 처리 **#77** (머지 완료 PR #81)(1~1.5일): 주소 우편번호·도로명·상세 분리(다음 우편번호, V18), 결제 오류 코드 정리·화면 문구
  3. 토스페이먼츠 테스트 모드 **#78** (머지 완료 PR #82 — 부분 환불·가짜 PG·Redis DNS 수정 포함)(2~3일): **공식 문서 공개 테스트 키**, 서버 승인 시 금액을 주문 총액과 대조, 결제 키 저장(V20 — V19는 배달 요청사항에 사용), 취소 연동
  4. 소셜 로그인 (브랜치 `feat/79-social-login`, 구현·자동 테스트 완료·미커밋, 실제 공급자 확인 대기)(2.5~4일): **카카오 + 구글**(공급자 2개 이상 구조), 성공 시 기존 Refresh 쿠키 발급, 소셜 계정 연결 테이블(V22), 신규는 CUSTOMER. 키는 사용자가 발급해 `.env`에
- **배포 데모 핫픽스 후속 (2026-11-24)**: ① 관리자 결제 목록 API + 화면(부분 환불·전액 환불 연결) ② 관리자 화면 수수료율·재집계·집계 실패 기록 연결(API는 있음) ③ 고객 주문 실시간(SSE) 필요 시 다중 인스턴스 구조와 함께 검토(현재 폴링) ④ Vercel `/actuator/*`를 404로 돌릴지(현재 SPA 200, 기능 영향 없음)
- 개선 후보: DLT 재처리 CLI 강제 종료 시 남는 락 `lock:dlt-reprocess`(TTL 30분, 종료 훅 해제 또는 짧은 TTL + 연장, `docs/kafka-outbox.md` 7-3)
- 그 밖: Alertmanager 연동, Redis 고가용성, 이벤트 테이블 파티셔닝(대용량 시),
  ~~부분 환불~~(#78 브랜치, V21 — 환불 기록 1:N로 해결, 주문-결제 @ManyToOne 전환은 재결제가 필요할 때), 주간·월간 지급, 외부 연동(실제 알림 발송 채널·송금)은 마지막

## CLAUDE.md에서 옮긴 기록 (2026-12-28 이동, 내용은 작성 당시 그대로)

### #98까지의 상태
- 작업 기록(진행 상황·다음 작업·남은 후속·로컬 데이터)은 `docs/WORKLOG.md` — 필요할 때만 Grep으로 해당 부분 읽기
- 무료 배포 구성(Render Free + Neon + Upstash + Vercel, Kafka 없이 `prod,prod-free`) — #86(PR #87)·#90(PR #91)·#92(PR #93)·#94(PR #95)·#96(PR #97)·#98(PR #99, `7002e80`) 모두 `main` 머지 완료(`develop`도 같은 커밋). Oracle VM 구성(`docs/operations.md` 8장)은 A1 확보 시용으로 보류. AppCDS는 Render 실측 후 결정. 마지막 Flyway V25(주문 목록 최신순 인덱스, #98 머지·재배포됨 — Render 로그로 V25 적용 확인은 남음). 기록 `docs/WORKLOG.md`
- 소셜 로그인 운영 노출 확인 완료(2026-11-23)
- 배포 데모 체험(#92 머지): 로그인 화면 고객·사장님·관리자 체험하기 버튼(서버 `GET /api/users/demo-accounts`, 관리자는 비밀번호 없는 `POST /api/users/demo-login/admin`), 데모 관리자는 데모 데이터만(`DemoAdminScope`), 시더 2단계(승인 대기 신청 + 지난 3일 정산), 데모 데이터 초기화(`POST /api/admin/demo-data/reset`, 정산 관리 화면 버튼). `VITE_DEMO_ACCOUNTS` 폐기. 배포에서 동작 확인됨(2026-11-24 점검), Render 로그 `데모 정산 생성 완료`는 미확인 (`docs/operations.md` 9-6). 로컬 계정(`adm6118974` 등)은 배포 DB에 없음
- 포트폴리오 문서(Claude Docs, `https://claude.ai/artifact/C1wUY49pTnSuVZPSybJG8F`) 2026-11-24 갱신: 테스트 1001건·프론트 116건·V25·주문 목록 최신순(keyset `(created_at, id)`, 재측정 안 함 명시), 문서 뒤 배포 점검 보고서의 깨진 목록 정리·점검 목록 체크
- 검증 기준(2026-11-24, #98 머지 기준): 백엔드 114클래스 1001건 + 프론트 `npm test` 116건·`npm run build` (통합 테스트는 Docker Desktop 실행 필요)
- 비밀번호 찾기 "네트워크 오류"(#94에 포함, 머지됨): 서버 202 빈 본문을 `client.ts`가 `res.json()`으로 읽어 SyntaxError → 빈 본문이면 `undefined`. 재설정 메일 발송 자체는 배포에서 정상 확인. 콘솔의 `owner-applications/me` 404는 신청 없음(정상)
- 관리자 사장님 전환 신청 화면(#96, PR #97 머지): 일반 회원 신청이 체험 관리자 목록에 없는 것은 `DemoAdminScope` 필터(의도, 안내 문구) — 저장 확인은 Neon `owner_applications` 조회. 거절은 행 아래 사유 입력 폼(필수·255자, `frontend/src/admin/ownerApplications.ts`). 기록 `docs/WORKLOG.md` 4-1·4-2
- 배포 데모 핫픽스(#94, PR #95 머지 `179ca2f` — 위 비밀번호 찾기 수정과 함께): 첫 결제 503(`RedisWarmup`·prod-free Redis 연결 3초·명령 2초, 원인은 Render 로그로 확정 필요), 시드 주문 시각(주문→결제→배달 순), 고객 주문 10초 폴링(`usePolling`, SSE 아님), 장바구니 회원별 localStorage, 정산 기본 날짜(`GET /api/admin/settlements/latest-date`), 로그인 후 역할 맞는 화면만(`postLoginPath`), 데모 계정 소셜 연결·사장님 전환 403 `DEMO_ACCOUNT_PROTECTED`, 사장님 주문은 선택 매장 API(`/api/stores/{id}/orders`), 문구 3건(데모 결제 승인·알림 Kafka 제거·데모 403 완성 문장)
  - 배포 후 남은 확인: Render 로그 `Redis 연결 예열 완료`, 문의 코드 `fc34b452…` 예외 종류 (배포 확인 목록 `docs/WORKLOG.md` 2026-11-24는 브라우저 점검 완료 — 아래 #98 "남은 확인")
  - 후속(이번 범위 밖): 관리자 결제 목록 API 없음(환불·부분 환불·수수료율·재집계 API는 있고 프론트 미연결), Vercel `/actuator/*`는 SPA 200(의도, 프록시 불필요) — `docs/WORKLOG.md` 남은 후속
- #98 (브랜치 `fix/98-password-reset-token-auth-layout`, PR #99 머지 `7002e80`, 2026-11-24), 기록 `docs/WORKLOG.md`·`docs/local-verification.md` 11장
  - 재설정 링크가 이메일 입력 화면으로 열림: 원인은 `useState` 초기값 안의 `replaceState`(렌더가 다시 시작되면 빈 주소를 읽음) → `frontend/src/auth/useFragmentToken`(렌더는 읽기, 지우기는 useEffect·`history.state` 유지), 이메일 인증도 같은 훅, 깨진 링크 안내(`readFragmentToken`)
  - AuthShell 화면(비밀번호 찾기·이메일 인증·소셜 결과) 앱 헤더 중복 제거 — `frontend/src/routes/layoutPaths`
  - 전환 신청 거절 성공 → 거절됨 탭 자동 전환 / 장바구니 판매 종료 확인(`frontend/src/cart/cartValidation`, `GET /api/menus/{id}` 404·매장 불일치 → 안내·빼기·주문 막음)
  - 주문 목록 최신순(주문 시각 내림차순, 같으면 id 내림차순 `OrderRepository.NEWEST_FIRST`): `/api/orders`(OFFSET·keyset)·`/api/stores/{id}/orders`. keyset API 형태 유지(서버가 `afterId` 주문 시각을 읽음, 없는 id 400). V25 인덱스 `(user_id|store_id, created_at, id)`로 V12 교체. 프론트 `owner/derive.compareNewestFirst`(홈 대기열은 오래 기다린 순). 성능 재측정 안 함 — `docs/performance.md` 12장
  - 신청 시각 2시간 차이는 데모 시더 `minusHours(2)`(버그 아님, 코드 변경 없음)
  - 완료: 머지 → Render·Vercel 재배포 → 데모 데이터 초기화 → 배포 브라우저 점검(2026-11-24, 결과는 포트폴리오 문서 뒤 "배포 브라우저 점검 보고서": 막히는 버그 없음, 작은 문제 9개) → 포트폴리오 문서 갱신
  - 남은 확인: 실제 메일로 재설정·로그인(`docs/local-verification.md` 11-4), Render 로그(시작 로그 3줄·V25·문의 코드 `fc34b452…`), 깨우기 배너·Safari·소셜 로그인·일반 회원 전환 신청(Neon)
  - 점검에서 나온 작은 문제(미착수): providers 순서 `["google","kakao"]`, 결제가 "데모 결제 승인" 화면 없이 바로 완료(배포에는 토스 키가 없어 모의 결제라 정상), 장바구니 합계에 판매 종료 메뉴 포함, 정산 화면 초기화 1분 제한 배너가 남음, 고객 로그아웃 직후 빈 화면, 데모 계정에 이메일 등록 안내, 비밀번호 찾기 헤더가 로그인 상태에도 "로그인", 시드 주문 #109 주소가 실제 주소처럼 보임, 관리자 전환 신청 시 "권한이 없습니다"(역할상 정상)
  - 후속: Brevo 발신 도메인 인증·스팸 분류(운영 설정)
- 통합 테스트 삭제 순서(FK): `payment_idempotency_keys`·`pg_cancel_requests`·`settlement_refunds` → `payment_refunds` → payments, `payment_attempts`(V32) → orders,
  `refresh_tokens`·`owner_applications`·`social_accounts`·`password_reset_tokens`·`email_verification_tokens` → users
- 로컬 포트: 호스트 6379·8080·8090은 다른 프로젝트 → Redis 6380, compose 앱 `APP_PORT=8091`, Kafka 9094. 로컬 실행은 `docker compose up -d db redis kafka`(로컬 데이터는 compose DB 5432) + `SERVER_PORT=8091 ./gradlew bootRun` + `frontend`에서 `npm run dev`(5173, `.env`가 8091을 봄). 끌 때 bootRun·vite 작업을 멈춰도 java·node 프로세스가 남을 수 있어 포트 확인
- 로컬 테스트 데이터·계정(`adm6118974`·`fc110847`·`demo70c1`, 비밀번호 password123)은 지우지 않음

### eGovFrame 고도화 (2026-12-23, P0·P1·P2 완료 · PR #101 `main` 머지·배포됨)
- 방향(사용자 승인): 기존 앱(Boot 4.1·JPA)은 유지하고, 없는 운영 관리 기능만 별도 모듈 `backoffice/`로 추가. eGovFrame 5.0.2가 Boot 3.5.6·Spring 6.2.11 기준이라 기존 앱에 직접 넣거나 기존 앱을 낮추지 않음
- P0 완료: eGovFrame + MyBatis 기동, PostgreSQL 18(V1~V25) 조회, 기존 앱 JWT 검증. `backoffice` 테스트 13건 통과
- P1-1 공통코드 완료: V26(`common_code_groups`·`common_codes`), `/api/backoffice/code-groups`, 프론트 `/admin/codes`(`VITE_BACKOFFICE_ENABLED=true`일 때만). 테스트 `backoffice` 22건·기존 앱 1001건·프론트 120건 통과, 임시 DB로 두 앱 + 브라우저 확인. V26~V31은 배포 DB에 적용됨(2026-12-23), 로컬 compose DB에는 아직(기존 앱을 새 코드로 띄우면 적용)
- P1-2 주문·매출 통계 완료: `GET /api/backoffice/statistics/sales`(최대 90일), 프론트 `/admin/statistics`. 마이그레이션 없음(100만 건 측정 후 인덱스 추가 안 함). 매출은 결제일·환불은 환불일 기준(정산은 배달완료일). 테스트 `backoffice` 29건·프론트 125건 통과, 임시 DB + 브라우저 확인. 기존 앱 코드는 안 바뀌어 재실행 안 함
- P1-3 통합 검색·처리 이력 완료: `GET /api/backoffice/search?q=`·`/histories?type=&page=`, 프론트 `/admin/lookup`(탭 2개). 마이그레이션 없음. 이력은 기존 기록(정산 이력·전환 신청·환불)을 합친 것이고 환불 처리자·수수료율 변경은 V29부터 기록됨. 테스트 `backoffice` 41건·프론트 127건 통과, 임시 DB + 브라우저 확인. 기존 앱 코드는 안 바뀌어 재실행 안 함
- 사장님 주문 거절 + 자동 환불 완료(기존 앱, V27): `PATCH /api/orders/{id}/reject`·`GET /api/order-reject-reasons`. 새 상태 없이 `ORDER_CANCELLED` + `orders.reject_*`(`entity.OrderRejection`), 결제는 고객 취소와 같은 `Payment.cancel()`·토스 취소 경로, 고객 알림 `ORDER_REJECTED`. 사유는 공통코드 `ORDER_REJECT_REASON`에서 읽고 이름을 복사해 저장. 전체 테스트 118클래스 1031건·`backoffice` 41건·프론트 129건 통과, 임시 DB + 브라우저 확인(`docs/api.md` 주문 거절 장)
- 주문 생성 중복 방지 완료(기존 앱, V28): `POST /api/orders`에 선택 헤더 `Idempotency-Key`. Redis 없이 `orders.idempotency_key`·`request_hash` + `(user_id, idempotency_key)` UNIQUE, 동시 요청은 `pg_advisory_xact_lock`으로 대기. 재전송은 주문의 현재 상태를 201 + `Idempotent-Replayed`로. 프론트 `cart/orderKey`. 전체 테스트 119클래스 1045건·`backoffice` 41건·프론트 134건 통과, 임시 DB + 브라우저 확인(`docs/api.md` 주문 생성 장)
- 환불 처리자·수수료율 변경 이력 완료(기존 앱 V29 + `backoffice`): `payment_refunds.refunded_by`(이전 환불은 NULL), `store_fee_rate_histories`(값이 바뀔 때만, 매장 행 잠금). 조회는 처리 이력 `type=FEE_RATE`. `backoffice`는 V29 이상 필요, `grants.sql` 재실행 필요. 수수료율을 바꾸는 통합 테스트는 `store_fee_rate_histories` → stores 순으로 삭제. 전체 테스트 120클래스 1049건·`backoffice` 43건·프론트 135건 통과, 임시 DB + 브라우저 확인
- 가게 정보 수정 완료(기존 앱, V30): `PUT /api/stores/{id}`(이름·소개 `stores.description`, 본인 매장만), 매장 행을 잠그고 수정(동시 수수료율 변경을 덮지 않도록). 이름은 주문·정산에 복사되지 않아 지난 화면에도 새 이름. 프론트 내 매장 "정보 수정"·고객 매장 상세 소개. 전체 테스트 120클래스 1054건·`backoffice` 43건·프론트 135건 통과, 임시 DB + 브라우저 확인
- 전체 테스트를 2갈래로 돌리면 약 4분 30초(`maxParallelForks = 2`를 init 스크립트로 지정, `build.gradle`은 그대로)
- 커밋 완료(2026-12-23, 사용자가 직접): `feat/100-egov-framework`(이전 이름 `feat/egov-framework`)에 5개 `50355a1`(서버·V26~V31) → `ff787d7`(backoffice) → `3a24ebe`(화면) → `364ad94`(CI·Compose) → `6bc8ae5`(문서). `CLAUDE.md`는 `.git/info/exclude`라 커밋 대상 아님
- **이슈 #100 · PR #101 → `main` 머지 완료(2026-12-23, `bb8c2e3`)**, 이슈 닫힘. PR과 `main` 모두 GitHub Actions 전부 통과(CI·Backoffice·Frontend의 build·image, `backoffice` 43건). 로컬은 아직 `feat/100-egov-framework`, `origin/develop`은 `7002e80`(#99)에 머물러 있음
- 배포 확인(2026-12-23): Vercel 배포 완료, Render 새 버전 기동(`/actuator/health` UP, `/api/stores` 응답에 V30 `description` 있음 → Flyway가 끝까지 적용돼야 기동하므로 V31까지 적용됨). 무료 배포에 `backoffice`는 없음
  - 배포 브라우저 확인 완료(2026-12-23, 체험 계정, 데모 치킨): #124 결제 → 사장님 실시간 표시 → 수락·조리·배달·완료(고객 화면 자동 갱신), #125 거절 → 고객에게 사유·결제 취소 표시, #126 결제 후 고객 취소 → 사장님 토스트와 목록 1~2초 안에 반영(이벤트 저장 성공 = V31 적용 확인). 확인용 주문 3건은 배포 데모 데이터에 남아 있음("데모 데이터 초기화"로 정리 가능)
  - 주의: 새 상태·이벤트가 저장된 뒤 이전 버전으로 되돌리면 그 데이터를 읽지 못함
- `backoffice` 규칙: Maven(`cd backoffice && ./mvnw package`, Docker 필요), 기본 포트 8092, `JWT_SECRET`은 기존 앱과 같은 값. Flyway는 기존 앱만 실행, DB는 전용 계정 `delivery_backoffice`로 접속(새 테이블·컬럼이 필요하면 `backoffice/db/grants.sql`에 추가), 쓰기 서비스는 `rollbackFor = Exception.class`(업무 예외가 체크 예외), 역할은 토큰이 아니라 DB 기준, 헬스 체크 외 전부 ADMIN
- CI에 `backoffice` 빌드·테스트 추가(`.github/workflows/backoffice.yml`, `backoffice/**`·마이그레이션 변경 시): 깨끗한 리눅스 컨테이너와 GitHub 실제 실행(PR #101) 모두 통과
- `backoffice/Dockerfile` + CI 이미지 빌드(`ci.yml`·`backoffice.yml`의 `image` 작업, 푸시 없음) 추가: 두 이미지를 임시 네트워크에 함께 띄워 확인
- Compose `web` 프로필 추가(`docker compose --profile web up --build`, http://localhost:8088, `.env`에 `BACKOFFICE_DB_PASSWORD` 필수): Nginx(`frontend/Dockerfile`·`nginx.conf`)가 화면 제공 + `/api`·`/api/backoffice` 전달, DB 계정은 `backoffice/db/setup.sql`로 자동 준비, `app`에 헬스 체크 추가. 기본 `up`의 서비스는 그대로. 별도 프로젝트 이름으로 띄워 확인(사용자 로컬 compose에는 아직 적용 안 됨)
- 조리 상태 완료(기존 앱, 마이그레이션 없음 → 번호 사용 안 함): `ORDER_ACCEPTED → COOKING → DELIVERING → DELIVERY_COMPLETED` 한 단계씩만(건너뛰기 409), 기존 수락 주문은 그대로 이어서 진행. 프론트 다음 단계는 `orders/orderFlow`에만 정의, 사장님 라벨 `ownerStatusLabel`. 조리·배달 시작은 고객 알림(Outbox) 없음. 새 상태가 저장된 뒤 이전 버전 앱으로 되돌리면 그 주문을 읽지 못함. 테스트에서 배달완료까지 가려면 `COOKING`·`DELIVERING`을 거쳐야 함. 전체 테스트 120클래스 1080건·프론트 138건 통과, 임시 DB + 브라우저 확인(`backoffice`는 코드 변경 없어 재실행 안 함)
- React Testing Library 도입 완료: 도구 `frontend/src/test/renderApp.tsx`(`fetch`만 가짜), 화면 테스트 파일 첫 줄에 `// @vitest-environment jsdom`. 주문 관리·주문 상세·내 매장 20건, 프론트 합계 27파일 158건. `jsdom`은 29 고정(30부터 Node 24.15 필요). `npm audit`의 개발용 3건은 기존 `vitest` 3 쪽이라 메이저 업데이트가 필요(미착수, 운영 의존성은 0건)
- P2 문서 3종 완료(전이도·트러블슈팅·리뷰 체크리스트) → P2 끝
- 고객 주문 취소 시 사장님 알림 완료(기존 앱, V31): 결제한 주문의 취소만 `ORDER_CANCELLED` 이벤트(사장님에게만, 실시간 알림 포함), 결제 전 취소는 알리지 않음. 화면 문구는 `frontend/src/owner/orderEventToast`(관리자 환불을 "고객 취소"로 보여 주던 것도 수정). 화면 테스트에서 실시간 이벤트는 `renderApp`의 `emit`. 이전 버전 서버는 새 종류를 읽지 못해 되돌리면 DLT로 감. 전체 테스트 121클래스 1085건·`backoffice` 43건·프론트 28파일 161건 통과, 임시 DB + 브라우저 확인
- 임시 DB로 앱을 띄울 때는 `SPRING_PROFILES_ACTIVE=dev` 필수(`local`은 `DB_URL`을 무시하고 로컬 DB 5432에 접속), 루트 `.env`(Slack 발송 설정)를 읽지 않도록 다른 폴더에서 실행
- 2026-12-23 마무리: P2 문서 3종 → 고객 취소 알림(V31) → 커밋 5개·이슈 #100·PR #101 머지 → `main` CI 통과 → 배포 브라우저 확인까지 끝. eGovFrame 도입 TIL 초안(실제 코드 예시 포함)은 대화로 전달, 저장소에는 파일 없음(근거는 `docs/egovframe-adoption.md`)
- `origin/develop`은 #99에 머물러 있음(계속 쓰면 `main`과 함께 맞추기)
- 다음: P3 배포(AWS EC2, 비용 승인 후) — 시작 전 승인 확인
- 주의: 체험 관리자는 쓰기만 막혀 있음(GET 외 403) → 회원·주문을 조회하는 API는 `DemoScope.visibleOwner`(데모 매장)·`visibleUsernames`(데모 회원 아이디)를 SQL 조건으로 넘겨 제한(통계·검색·이력에 적용됨)
- 남은 확인: 외부 공개 전 eGovFrame 5.1 Final 출시 여부(Boot 3.5 무료 지원 종료)
