# 로드맵

## 지금 로드맵 — 실제 검증과 마무리 (2026-12-27 ~ 2027-01-10)

목표는 기능 확장이 아니라 **실제 환경에서 검증한 증거**를 남기고 01-06에 기능을 동결하는 것.
일정이 밀리면 3단계(관리자 결제 화면)를 먼저 줄이고 1·2단계는 지킨다.

| 단계 | 기간 | 작업 | 상태 |
|---|---|---|---|
| 1 | 12-27 ~ 12-28 | 배포 데이터 확인 | 완료 (12-27) |
| 2 | 12-29 ~ 12-31 | 실제 토스 테스트 키·Slack 검증 | 검증 완료 (12-28), Render 키 적용 여부만 결정 |
| 3 | 01-02 ~ 01-05 | 관리자 결제 목록·환불 화면, UI 버그 2건 | 완료 (12-27) |
| 4 | 01-06 | README 정리, 기능 동결 | README·문서 정리함 (12-28), 시연 영상 남음, 동결은 01-06 |
| 5 | 01-07 ~ 01-10 | 면접 준비·지원 (개발 없음) | 예정 |

### 1단계. 배포 데이터 확인
- [x] Render에 정산 보충 수정(PR #105)이 배포됐는지 확인
- [x] 12-23 정산이 생겼는지 확인: 12-26 19:09 자동 생성, 이후 기동에서 중복 없음 (`docs/WORKLOG.md`)
- [x] Neon에서 부분 환불 버그의 영향을 받은 정산 조회 (`docs/settlement-policy.md` 12장 SQL): 후보 0건
- 완료 기준: 결과를 `docs/WORKLOG.md`에 기록. 영향받은 정산이 있으면 기존 행은 고치지 않고 보정 방법을 따로 정함

### 2단계. 실제 토스 테스트 키·Slack 검증
- [x] 로컬에서 승인·전액 취소·부분 환불 (12-27 완료, `docs/WORKLOG.md`)
- [x] 결제창을 닫으면 "네트워크 오류"로 안내되는 버그 수정 (12-27)
- [x] 12-27 거래로 토스 일 대사 (12-28 완료): 2건, 승인 9,500원·취소 6,500원 일치, 불일치 0건
- [x] Alertmanager에서 실제 Slack으로 장애·해결 메시지 수신 (12-28, `AppDown`)
- [ ] 결정 대기: 로컬은 통과함. Render에 테스트 키를 넣을지 결정 (넣으면 체험 결제가 모의 결제에서 토스 결제창으로 바뀜)
- 완료 기준: 성공·실패 결과와 캡처를 문서에 기록. 거래 조회가 테스트 모드에서 안 되면 우회하지 않고 한계로 적음
- 실패가 나오면 그 수정이 3단계보다 먼저

### 3단계. 관리자 결제 목록·환불 화면 (이슈 1개)
12-27에 앞당겨 완료함 (PR #107)
- [x] `GET /api/admin/payments`: 상태 필터, id 내림차순 페이징 (PK 순서라 새 인덱스 없음)
- [x] 체험 관리자는 데모 매장 결제만 조회 (SQL 조건)
- [x] 화면 `/admin/payments`: 목록, 전액 환불, 부분 환불(금액·사유), 환불 가능 금액 표시
- [x] 부분 환불 중복 제출 방지: 서버 멱등 키(V35)로 결정
- [x] 장바구니 합계에서 판매 종료 메뉴 제외
- [x] 고객 로그아웃 직후 빈 화면: 12-27에는 재현되지 않음(12-28에 확인해 수정, 4단계). 대신 로그아웃 요청이 실패하면 아무 안내 없이 화면이 그대로 남는 버그를 찾아 수정
- [x] 머지 후 배포 확인: 체험 관리자로 1,000원 부분 환불 (`docs/WORKLOG.md`)
- 완료 기준: 권한·데모 범위·환불 화면 테스트, 전체 테스트 통과, `docs/api.md` 갱신, 배포 확인

### 4단계. README 정리·기능 동결
- [x] 주문 상태 설명에 조리·배달 단계 반영
- [x] keyset 17.6ms는 정렬·인덱스 변경(V25) 전 측정값임을 표시
- [x] 2단계 결과로 "검증 범위" 표 추가 (12-28 토스 일 대사·Slack 수신까지 반영)
- [x] 낡은 설명 수정: 토스 키 발급 안내, 이메일 인증, CORS, 테스트 건수. 체험 주소 추가
- [x] 화면 캡처 교체 (12-27, 5장. Grafana Outbox 화면은 11-22 것 그대로)
- [x] 대사 화면 표에서 "닫기" 버튼이 오른쪽으로 밀려 안 보이던 문제 수정, 캡처 추가 (12-27)
- [x] PR #109 머지, 배포에서 결제 화면 확인 (12-28. 대사 화면은 체험 관리자에게 보이지 않아 로컬에서만 확인)
- [x] 로그아웃 직후 빈 화면, 로그인 상태의 비밀번호 찾기 헤더 수정 (12-28)
- [x] 장애 실험 재실행 (12-28, 160건 금액 일치)
- [ ] 시연 영상·GIF를 찍어 README에 추가
- 이후에는 버그 수정만 함

### 이번에 하지 않는 것
- 여유가 있을 때: 수수료율·재집계 화면, 나머지 UI 문제, `vitest` 메이저 업데이트, DLT 재처리 락 정리
- 조건이 생길 때: AWS EC2 배포(비용 승인 또는 지원 공고 요구)
- 하지 않음: MSA 전환, Kubernetes, Redis 고가용성, 이벤트 테이블 파티셔닝, SSE 다중 인스턴스

## 지난 로드맵 (기록)

아래는 모두 끝났거나 방향이 바뀐 계획이다. 결정한 이유를 남기려고 지우지 않는다.

### 남은 작업 견적 (2026-11-20)

프론트엔드 연동 전 백엔드 목록(#59·#61·#62·#63)이 끝난 뒤 남은 4건의 범위·견적·순서.
견적은 혼자 작업하는 기준의 **작업일(하루 약 6시간)** 이며, 기존 코드·문서 재사용을 전제로 함.

| 순서 | 이슈 | 작업 | 견적 | 산출물 |
|---|---|---|---|---|
| 1 | ~~#67~~ 완료 | Prometheus·Grafana 모니터링 확인 | 1 ~ 1.5일 (실제 1일 이내) | 대시보드 보강, 알림 규칙 발생 확인, `docs/local-verification.md` 5장 |
| 2 | ~~#68~~ 완료 | k6 쓰기 경로 부하 테스트 수치 | 2 ~ 3일 (실제 1일 이내) | `perf/k6/order-payment.js`, `docs/performance.md` 11장 |
| 3 | ~~#69~~ 완료 | Kafka 알림 → Slack 발송 | 1.5 ~ 2일 | `event.SlackNotificationSender`, `docs/architecture.md` Kafka 장 |
| 4 | ~~#70~~ 완료 (PR #75) | 프론트엔드 | 10 ~ 14일 | `frontend/` (고객·점주 화면) |
| | | **합계** | **약 15 ~ 20일** | |

### 순서를 이렇게 정한 이유

- **모니터링 먼저**: 대시보드에 Outbox·알림·Redis 패널이 없음(현재 HTTP·JVM·HikariCP 5개뿐) → 먼저 채워야 k6 측정 중 병목(커넥션 풀·Outbox 지연)을 같이 볼 수 있음
- **k6 다음**: 지금 수치는 목록(읽기) API뿐(#40·#54). 쓰기(주문·결제)는 Outbox 기록·멱등성 키·락이 걸려 있어 포트폴리오에서 질문받기 쉬운 부분
- **Slack은 백엔드 마지막**: 발송기 인터페이스(`NotificationSender`)가 이미 있어 구현 범위가 작음. 측정이 끝난 뒤 붙여야 k6 결과에 외부 호출 지연이 섞이지 않음
- **프론트는 마지막**: API·인증 규칙이 확정된 상태(`docs/api.md` "인증 토큰" 절)에서 시작해야 재작업이 적음. 기간이 가장 길어 중간에 백엔드가 바뀌면 손해가 큼

### 1. 모니터링 확인 (#67) — 1 ~ 1.5일

현재 상태: compose에 `prometheus`(v3.5.0)·`grafana`(12.1.0), 앱 관리 포트 8081 스크레이프, 알림 규칙 9개(`monitoring/alerts.yml`), 대시보드 `delivery-app.json` 패널 5개.

> **완료 (2026-11-20)**: 패널 5 → 18개(행 4개), 규칙 4개 firing 확인, 점검 중 발견 3건 수정 — 결과 `docs/local-verification.md` 5장

| 작업 | 견적 |
|---|---|
| Prometheus targets UP·규칙 로드 확인, 메트릭 이름이 규칙 식과 맞는지 점검 | 0.25일 |
| 대시보드 패널 추가: Outbox 대기·실패·DLT, 알림 발송 성공·실패·소비 지연, Redis 명령 실패, 스케줄러 락 | 0.5일 |
| 장애 재현으로 규칙 발생 확인: Redis 중지 → `RedisCommandFailures`, Kafka 중지 → `OutboxPublishDelayed` 등 (pending → firing) | 0.25 ~ 0.5일 |
| 결과·스크린샷 문서화 | 0.25일 |

- 위험: 규칙의 `for:`가 길면 재현에 시간이 걸림 → 확인용으로만 짧게 바꾸지 말고 기다리거나, 임계값 판단 근거를 문서에 적음
- 제외: Alertmanager 연동(남은 후속 목록 유지). 필요하면 #69 Slack 웹훅을 재사용할 수 있음

### 2. k6 쓰기 경로 부하 테스트 (#68) — 2 ~ 3일

현재 상태: `perf/k6/list-api.js`(읽기 5종), `perf/seed.sql`(30만 건), 측정 절차 `docs/performance.md` 3장.

| 작업 | 견적 |
|---|---|
| 시나리오 스크립트: 고객 로그인 → 주문 생성 → 결제(`Idempotency-Key`) | 0.5일 |
| 멱등성 시나리오: 같은 키로 동시 결제 N건 → 결제 1건·나머지 재응답 확인(정합성 check) | 0.5일 |
| 측정: 동시 사용자 단계별(예: 10·20·50) p95·처리량·오류율, 그때의 HikariCP 대기·Outbox 대기 건수 | 0.5 ~ 1일 |
| 병목 분석(EXPLAIN·락 대기) + 문서화 (`docs/performance.md` 11장, 7장 환경 차이 그대로 적용) | 0.5 ~ 1일 |

- 위험: 노트북 1대에서 앱·DB·Kafka·k6가 경합 → 절대 수치보다 단계별 추세·병목 위치를 기록
- 측정 중에는 `notification.dispatcher`를 로그 발송기로 둠 (Slack 호출 지연 배제)
- 개선이 필요한 병목이 나오면 별도 이슈로 분리 (견적에 포함하지 않음)
- 결과(2026-11-20): 처리량 상한 약 300 흐름/s(노트북 CPU 경합, 풀 20도 같음), 같은 키 동시 결제 중복 0건,
  Outbox 발행 상한 약 92건/s < 결제 속도 → 별도 이슈 후보 (`docs/performance.md` 11장 "개선 후보")

### 3. Kafka 알림 → Slack 발송 (#69) — 1.5 ~ 2일

현재 흐름: `delivery-events` → `NotificationEventListener` → `notifications`(PENDING) → `NotificationDispatcher` → `NotificationSender`(기본 로그).
→ Kafka 쪽은 그대로 두고 **발송기 구현만 추가**.

| 작업 | 견적 |
|---|---|
| `SlackNotificationSender`(Incoming Webhook, 연결·읽기 타임아웃, 비 2xx는 예외 → 기존 재시도·FAILED 재사용) | 0.5일 |
| 설정: `notification.sender=slack` + `SLACK_WEBHOOK_URL`(기본값 없음), prod에서 slack 선택 시 URL 필수(`ProdProfileGuard`) | 0.25일 |
| 테스트: 단위(MockWebServer 또는 `MockRestServiceServer`로 성공·4xx·5xx·타임아웃), 설정 분기 테스트 | 0.5일 |
| 실제 워크스페이스로 수동 확인 + 문서화 | 0.25 ~ 0.5일 |

- 정책: 알림 문구에 개인정보 없음(현재 주문 번호·금액·user id만) → 그대로 유지. 웹훅 URL은 비밀값이라 로그에 남기지 않음
- 한계: Slack은 사용자별 채널이 아니라 **운영 채널 1곳**으로 보내는 데모용 채널임을 문서에 명시. 중복 발송 가능성(발송 후 기록 전 종료)은 문구에 notification id를 넣어 식별
- 레이트 리밋(웹훅 초당 약 1건): 429는 예외로 처리해 다음 주기에 재시도, 배치 크기는 설정으로 조절

### 4. 프론트엔드 (#70) — 10 ~ 14일

연동 규칙은 `docs/api.md` 공통 사항·"인증 토큰" 절이 기준. 스택은 **React + TypeScript + Vite 제안**(CORS 기본 허용 5173과 맞음) — 확정은 이슈에서.

| 작업 | 견적 |
|---|---|
| 프로젝트 구성, API 클라이언트(Bearer, 401 `code` 분기, refresh single-flight, 앱 시작 시 refresh 1회) | 1.5 ~ 2일 |
| 인증 화면: 회원가입·로그인·로그아웃, 역할별 라우팅(`/api/users/me`) | 1일 |
| 고객: 매장·메뉴 목록 → 주문 → 결제(멱등성 키 생성) → 주문 목록(keyset)·단건, 내 결제 목록 | 3 ~ 4일 |
| 알림: 목록·안 읽은 개수·읽음 처리 | 1일 |
| 점주: 매장 주문 목록·상태 변경, 정산 내역 조회 | 2 ~ 3일 |
| 공통 오류 처리·로딩·페이징 UI, 수동 시나리오 점검, README·문서 | 1.5 ~ 3일 |

- 제외(필요 시 별도 이슈): 관리자 화면(정산 확정·지급·Outbox 재발행), 배포(다른 도메인이면 `SameSite=None` + HTTPS 필요 — CLAUDE.md 남은 항목)
- 위험: 화면 범위가 늘어나는 것. 고객 흐름 → 알림 → 점주 순으로 끝낼 때마다 동작하는 상태 유지

### 다음 작업 4건 (2026-11-21 사용자 결정)

#70 이후 순서대로, 각각 별도 이슈·브랜치.

| 순서 | 이슈 | 작업 | 견적 | 상태 |
|---|---|---|---|---|
| 1 | ~~#76~~ 완료 (PR #80) | 사장님 실시간 주문 알림 (SSE) | 1.5 ~ 2일 | 실제 1일 이내 |
| 2 | ~~#77~~ 완료 (PR #81) | 주소·결제 예외 처리 (우편번호·도로명·상세 분리 V18, 결제 오류 코드·화면 문구) | 1 ~ 1.5일 | 머지 완료 |
| 3 | #78 | 토스페이먼츠 테스트 모드 (공식 공개 테스트 키, 승인 금액 대조, 결제 키 저장 V20, 취소 연동) | 2 ~ 3일 | 구현·자동 테스트 완료 (2026-11-21), 실제 결제창 확인 대기 |
| 4 | 브랜치 `feat/79-social-login` | 소셜 로그인 (카카오 + 구글, 소셜 계정 연결 V22, 성공 시 기존 Refresh 쿠키) | 2.5 ~ 4일 | 구현·자동 테스트 완료 (2026-11-21), 실제 공급자 로그인 확인 대기 |

#### #76 결과
- 산출물: `GET /api/owner/order-events`, `event.OwnerOrderStreamRegistry`, `config.OpenEntityManagerInViewConfig`, 프론트 `api/orderStream.ts`·`owner/orderStreamController.ts`
- 견적에 없던 일: open-in-view 커넥션 점유 발견·수정, SSE 요청의 오류 응답 500 수정, graceful shutdown 지연 수정 (`docs/architecture.md` 실시간 주문 알림 장)
- 남은 것: 다중 인스턴스 브로드캐스트(Redis Pub/Sub) — 후속 과제로 문서화만

#### #77 결과
- 주소: V18(`zip_code`·`road_address`·`detail_address`, 기존 주문은 NULL — 백필 안 함), `entity.DeliveryAddress`(@Embeddable, 생성 시 검증 → 400 `INVALID_ADDRESS`), `delivery_address`는 한 줄 주소로 계속 채움 → 기존 조회·화면 영향 없음
- 오류 코드: `exception.ErrorCode`에 주문·결제 코드 추가, `Invalid*StatusException`에 code (`docs/api.md` 공통 사항 표)
- 프론트: `components/AddressFields`(다음 우편번호 embed, 실패 시 직접 입력), `address/validateAddress`, `api/errorMessages`(code별 문구), 이미 결제·취소된 주문 409 시 다시 불러오기
- 후속(같은 브랜치): 체험용 주소(기본값, 프론트만)·배달 요청사항(V19) — 이후 마이그레이션 번호가 하나씩 밀림(토스 V20, 소셜 V21)
- 남은 것: 실제 휴대폰 확인

#### #78 결과
- 산출물: `GET /api/payments/toss/config`·`POST .../checkout`·`POST .../confirm`, `pg.TossPaymentsClient`, `service.TossPaymentService`·`PgCancelService`·`PgCancelProcessor`, V20(`payments` PG 4컬럼, `pg_cancel_requests`), 프론트 `payments/tossSdk.ts`·`tossConfirm.ts`, `/payments/toss/success`·`/fail`
- 이슈 본문의 "V19"는 배달 요청사항(#77 후속)이 먼저 써서 V20
- 설계 판단: 승인·취소 모두 외부 호출을 트랜잭션 밖으로(승인 전후 이중 확인 + 보상 취소, 취소는 커밋 후 기록 기반 재시도), 결과 불명은 실패로 단정하지 않음 (`docs/architecture.md` 토스페이먼츠 장)
- 남은 것: 실제 테스트 결제창 확인(`docs/local-verification.md` 8장), 토스 대사(미기록 승인 찾기)·환불 진행 상태 화면 — 후속

#### #78 추가 작업 (2026-11-21, 같은 브랜치)
- 부분 환불(V21): 금액 지정·수수료 비율 환불(누적 기준 반올림)·환불 1건 단위 정산 차감, 기존 전액 환불 백필, 토스 부분 취소(잔액 확인으로 중복 방지). 사용자 결정: 금액 지정 / 수수료 비율대로 / 환불 기록만 1:N(주문-결제 1:1 유지)
- 가짜 PG 모드(`TOSS_MODE=fake`): 토스에 접속하지 않는 시연·장애 재현용, prod 기동 불가
- compose Redis 장애 시 503 5초 원인(Netty DNS 조회 약 4초) 확인·조치 → 약 1초 (`docs/architecture.md` Redis 장)
- 남은 것: 관리자 부분 환불 화면(지금은 API만), 가짜 결제창 브라우저 확인

#### 소셜 로그인 결과 (2026-11-21, 브랜치 `feat/79-social-login`)
- 산출물: V22(`social_accounts`, `users.password` NULL 허용), `social` 패키지(공급자 확장 지점 `SocialProvider` + 카카오·구글), `SocialAccountService`, `SocialAccountController`, 프론트 `/oauth/callback`·로그인 버튼·내 정보 연결
- 이슈 본문의 "V20"은 토스(V20)·부분 환불(V21)이 먼저 써서 V22
- 사용자 결정: 기존 회원은 로그인 후 직접 연결(이메일 자동 매칭 없음) / 결과는 Refresh 쿠키 + 프론트 refresh(URL에 토큰 없음)
- 설계 판단: 세션 대신 서명 쿠키(시작 기록·연결 요청), 관리자 연결 불가, 공급자 Access Token 미보관 (`docs/architecture.md` 소셜 로그인 장)
- 남은 것: 실제 카카오·구글 로그인 확인(`docs/local-verification.md` 9장 — 콘솔 키 필요), ~~소셜 전용 회원 비밀번호 설정~~(V23 비밀번호 변경에서 첫 설정으로 해결), ~~이메일 소유권 확인~~(V24 이메일 인증으로 해결 — 남은 것: 만료·사용된 재설정·인증 토큰 행 정리), 회원 합치기(필요 시)

### 배포 계획 (2026-11-22 사용자 결정: A안 = Oracle Cloud Always Free VM + Vercel, 무료 티어·포트폴리오용, 이슈 #86, 브랜치 `feat/86-deploy-oracle-vercel`)
- **저장소 쪽 준비 완료(2026-11-22)** — 절차·설계는 `docs/operations.md` 8장. 남은 것은 사용자 할 일(VM·Vercel·콘솔)과 배포 후 확인(8-7)
- 구성: 백엔드는 Oracle Always Free ARM VM 1대에 기존 compose(app·postgres·redis·kafka, 선택 monitoring) + Caddy(자동 HTTPS, 도메인 없으면 DuckDNS·sslip.io), 프론트는 Vercel
- 고른 이유: Kafka·Redis·SSE·Grafana를 그대로 시연. B안(Render·Koyeb 512MB + Neon + Upstash)은 무료 Kafka가 없어 알림·SSE가 멈추고, 휴면 후 Spring 기동 지연·Redis 명령 한도 문제
  (B안으로 갈 때도 코드 변경 없이 `SPRING_KAFKA_LISTENER_AUTO_STARTUP=false`·`SPRING_KAFKA_ADMIN_AUTO_CREATE=false`·`OUTBOX_PUBLISHER_ENABLED=false`로 Kafka 끔)
- 위험: Oracle 가입 카드 인증·리전 용량 부족, 유휴 Always Free 인스턴스 회수 가능, 무료 한도 변동(2026-06 ARM 2 OCPU·12GB로 축소됐다는 출처 있음 — 가입 전 확인)
- Refresh 쿠키: `*.vercel.app`과 API가 다른 사이트면 third-party 쿠키라 Safari 등에서 차단 → Vercel rewrite로 `/api/*`를 백엔드에 프록시해 같은 출처로 만드는 쪽을 우선 검토.
  SSE가 프록시로 끊기거나 버퍼링되면 SSE만 API 주소로 직접 연결(Bearer만 쓰므로 CORS로 충분)
- 저장소 쪽 할 일(Claude): 배포용 compose 파일, `Caddyfile`, `frontend/vercel.json`(SPA rewrite + `/api` 프록시), prod 환경변수 목록, `docs/operations.md` 배포 장
- 사용자 할 일: Oracle 가입·VM 생성(ARM, 보안 목록 80·443), 도메인, Vercel 프로젝트 연결, 카카오·구글 콘솔 Redirect URI
- 아래는 이전 메모(Vercel 결정 시점)
- Vercel은 프론트엔드(Vite 정적 빌드)만 올림 → 백엔드(Spring Boot·PostgreSQL·Redis·Kafka)는 컨테이너를 돌릴 곳이 따로 필요
- 프론트와 API 도메인이 다르면: Refresh 쿠키 `SameSite=None` + `Secure`(HTTPS 필수, `auth.refresh-token.*`), `CORS_ALLOWED_ORIGINS`에 Vercel 주소, `VITE_API_BASE_URL`
- 소셜 로그인: `SOCIAL_FRONTEND_CALLBACK_URL`을 Vercel 주소로, 카카오·구글 콘솔에 배포 API 주소의 Redirect URI 추가
- SPA 새로고침(`/owner/orders` 등 직접 접속) → `vercel.json` rewrite로 `index.html`
- 공개 데모는 `TOSS_MODE=fake`(prod 프로필 기동 불가 → 데모 전용 프로필 결정 필요) 또는 토스 테스트 키

### 결제 복구·대사 고도화 (2026-12-24, 이슈 #102 · PR #103 머지·배포 완료)

| 주차 | 작업 | 상태 |
|---|---|---|
| 1 | 결과를 모르는 승인 자동 복구 (V32) | 완료 (`8c72b74`) |
| 2 | 토스 일 대사 (V33) | 완료 (`0ef2232`) |
| 3 | 정산 대사·관리자 대사 화면 (V34), 부분 환불 정산 누락 버그 수정 | 완료 (`2769f42`) |
| 4 | 결제 메트릭·Alertmanager·장애 실험·README, DB 커넥션 점유 문제 수정 | 완료 (`f1ee023`) |

- 배포 확인: 체험 계정으로 주문 → 결제 → 취소 정상 (`docs/WORKLOG.md`)
- 당시 남은 것 4건(무료 배포 일 정산 집계 누락, 실제 토스 테스트 키, 실제 Slack 수신, 부분 환불 정산 영향 조회)은 12-28까지 모두 끝남
