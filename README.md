# Spring Delivery Mini

음식 배달 서비스를 소재로, **결제한 돈이 정산까지 1원도 어긋나지 않게** 만드는 데 집중한 백엔드 프로젝트입니다. 토스 응답이 사라지거나 서버가 죽어도 자동으로 결론을 내고, 매일 대사로 다시 확인하며, 어긋나면 Slack으로 알립니다. (스파르타 단기 심화 온보딩 과제에서 시작해 확장)

**체험하기**: https://spring-delivery-mini.vercel.app/login (고객·사장님·관리자 체험 버튼, 모의 결제라 실제 결제는 없음). 무료 서버라 쉬고 있었다면 깨어나는 데 2~3분 걸립니다.

## 핵심 요약
돈이 오가는 흐름(결제 → 정산 → 환불)에서 **중복·유실 없이 기록을 맞추는 것**을 중심으로 만들었습니다. 수치와 근거는 아래 [문제 해결 사례](#문제-해결-사례)에 있습니다.

| 주제 | 결과 |
|---|---|
| 결제 정합성 | PG 승인 결과를 모르면 실패로 단정하지 않고 조회 → 같은 요청만 재시도. 중복 결제·환불은 DB UNIQUE + 토스 멱등 키 + 재시도 전 잔액 확인으로 차단 |
| 장애 복구 | 토스 응답 유실·중단·앱 강제 종료를 넣은 **로컬 실험**(노트북 1대, 가짜 토스 서버)에서 결제 160건의 청구액과 기록이 모두 일치. 장애 직후 기록이 없던 승인 60건은 자동으로 기록하거나 취소 ([실험 기록](docs/payment-chaos.md)) |
| 외부 지연 격리 | 같은 실험에서 결제 20건 중 10건만 토스에 도착하는 것을 보고 DB 커넥션 점유를 발견. 토스가 2초 느릴 때 다른 API 최대 응답 **8.3초 → 0.085초** |
| 대사 | 토스 ↔ 결제, 결제 ↔ 정산을 매일 대조. 정산을 다른 코드로 다시 계산해 기존 **정산 누락 버그를 발견·수정** |
| 조회 성능 | 주문 30만 건에서 점주 주문 목록 **15,982ms → 19.0ms**(페이징·N+1 제거·EXPLAIN 근거 인덱스), 뒤쪽 페이지 keyset **426ms → 17.6ms**. 정렬을 최신순으로 바꾸기 전(V25 전) 측정값이고 이후 재측정하지 않음 |
| 정산 | 확정·지급된 기록은 고치지 않고 환불을 다음 정산에서 차감·이월, 회계 항등식을 테스트로 고정 |
| 이벤트 | Transactional Outbox + 멱등 Consumer + DLT 재처리 → Kafka가 멈춰도 결제는 성공하고 이벤트는 회복 후 발행 |
| 장애 분석 | SSE 연결이 DB 커넥션을 쥐던 문제(open-in-view) → 연결 유지 중 활성 커넥션 0, Redis 장애 응답 4~9초 → 1.02초(Netty DNS 조회 원인) |
| 검증 | 테스트 131개 클래스 1,161건(Testcontainers PostgreSQL·Redis·Kafka) + 운영 관리 모듈 43건 + 프론트 182건, 실제 토스 테스트 키 확인, 장애 실험, k6 부하 테스트, 알림 규칙 테스트 |

## 결제 한 건이 지나가는 길

```mermaid
flowchart LR
    c([고객]) -->|승인 요청| try[(승인 시도 저장)] --> toss{{토스 승인}}
    toss -->|응답 받음| rec[(결제 기록)]
    toss -.응답 없음 · 서버 종료.-> job[복구 작업<br/>토스에 조회만]
    job -->|승인됨| rec
    job -->|주문 취소 · 30분 경과| cancel[보상 취소]
    job -->|판단 불가| admin[관리자 확인]
    rec --> st[(일 정산)]
    rec <-.토스 일 대사.-> toss
    st <-.정산 대사.-> rec
    job & cancel & st -.메트릭.-> prom[Prometheus] --> am[Alertmanager] --> slack([Slack])
```

| 넣은 장애 | 장애 직후 기록 없는 승인 | 회복 후 결론까지 | 결과 |
|---|---|---|---|
| 토스는 승인, 응답이 사라짐 (40건) | 948,000원 | 11.2초 | 기록 30 · 주문 취소분 환불 10 |
| 토스 중단 503 (20건) | 0원 | 14.9초 | 청구 없음 확인 20 |
| 승인 중 앱 강제 종료 (20건) | 468,000원 | 재기동 후 7.3초 | 기록 20 |

위 표는 노트북 1대에서 가짜 토스 서버로 얻은 결과입니다. 앱·PostgreSQL·Redis·Kafka는 실제로 띄웠고, 복구 주기는 짧게 줄였습니다(운영 설정은 첫 확인이 1분 뒤). 직접 실행: `./gradlew bootJar && node perf/chaos/run.mjs`

### 검증 범위

| 환경 | 확인한 것 |
|---|---|
| 가짜 토스 서버 (장애 실험) | 응답 유실·중단·지연·앱 강제 종료 뒤 금액 일치 |
| 실제 토스 테스트 키 (로컬, 2026-12-27 ~ 28) | 승인, 완료 화면 새로 고침 시 중복 없음, 전액 취소, 부분 환불, 금액 조작 거부, 다음 날 일 대사(결제 2건, 승인 9,500원·취소 6,500원 일치, 불일치 0건) |
| 실제 Slack 채널 (로컬, 2026-12-28) | 앱 연결 끊김(`AppDown`) 장애·해결 알림 수신. 해결은 앱 대신 응답만 하는 임시 컨테이너로 확인 |
| 배포 환경 (Render·Neon·Upstash·Vercel) | 주문부터 배달 완료·거절·취소, 관리자 부분 환불, 일 정산 자동 집계와 정산 대사. 결제는 모의 결제이고 Kafka 없이 실행 |

**아직 확인하지 않은 것**: 실제 토스에서의 장애 복구, 여러 대 구성

<img src="docs/images/grafana-payment.png" alt="장애 실험 중 결제 대시보드" width="860">

### 무엇을 알리고, 왜 그 지표인가

| 알림 | 고른 이유 |
|---|---|
| `AppDown` | 앱이 죽으면 앱이 내보내는 메트릭으로는 알 수 없음 → 수집 실패 자체를 감시 |
| `PgResultUnknown` | 결과를 모르는 승인이 늘면 토스 장애 신호. 카드 거절은 평소에도 생기므로 넣지 않음 |
| `PaymentConfirmError` | 승인은 됐는데 기록하지 못했을 수 있음 |
| `PaymentAttemptNeedsReview` | 자동 복구가 판단하지 못한 결제라 사람이 봐야 함 |
| `ReconciliationMismatch` | 앞의 장치를 모두 통과한 오류를 잡는 마지막 확인 |
| `ReconciliationOverdue` | 불일치가 0건이어도 대사가 돌지 않았으면 안전한 것이 아님 |

앞의 두 알림은 장애 실험에서 발생부터 수신까지 확인했습니다(약 1분 30초, 가짜 Slack 웹훅). Redis·Kafka·정산 스케줄러 등 나머지 규칙은 [`monitoring/alerts.yml`](monitoring/alerts.yml)에 있습니다.

## 화면
로컬에서 가짜 PG 모드와 데모 데이터로 찍은 화면입니다 (2026-12-27).

| 로그인 — 카카오·구글 소셜 로그인, 역할별 체험 버튼 | 사장님 정산 — 정산 예정·입금 대기·지급 완료, 날짜별 전표 |
|---|---|
| <img src="docs/images/login.png" alt="로그인 화면" width="420"> | <img src="docs/images/owner-settlements.png" alt="사장님 정산 화면" width="420"> |
| **가짜 PG 결제창 — 응답 유실·PG 지연·금액 조작 재현** | **고객 주문 상세 — 진행 상태·결제 정보·배달 요청사항** |
| <img src="docs/images/fake-pg.png" alt="가짜 PG 결제창" width="420"> | <img src="docs/images/customer-order-detail.png" alt="고객 주문 상세" width="420"> |

**관리자 결제 관리 — 상태별 목록, 부분·전액 환불**

<img src="docs/images/admin-payments.png" alt="관리자 결제 관리 화면" width="860">

**관리자 대사 — 결제 원장과 정산 기록이 다른 건 (화면을 보여 주려고 임시 DB의 정산 금액을 일부러 바꿔 만든 불일치)**

<img src="docs/images/admin-reconciliation.png" alt="관리자 대사 화면" width="860">

<img src="docs/images/grafana-outbox.png" alt="Grafana Outbox·Kafka·알림 패널" width="860">

Grafana(2026-11-22) 대시보드의 Outbox·Kafka·알림 행: 결제 후 Kafka 발행·소비, 알림 Consumer 처리 시간, 알림 발송 누적이 보이고 Outbox 대기·DLT·Redis 실패는 0 ([로컬 확인 가이드 5장](docs/local-verification.md#5-모니터링--대시보드--알림-규칙-발생-67))

## 기술 스택

### 핵심 — 결제 정합성을 만드는 데 쓴 것
| 기술 | 맡은 역할 |
|---|---|
| Java 21 · Spring Boot 4.1.x · Spring Data JPA | 짧은 트랜잭션과 외부 호출 분리, 상태 전이 규칙 |
| PostgreSQL 18 · Flyway | 중복 결제·정산을 막는 최종 근거(UNIQUE·행 잠금·`SKIP LOCKED`), 스키마 이력 |
| 토스페이먼츠 결제창 SDK v2 · 코어 API | 승인·조회·취소·거래 조회 (테스트 모드, 가짜 PG 모드) |
| JUnit 5 · Mockito · Awaitility · Testcontainers | 실제 PostgreSQL·Redis·Kafka로 동시성·장애 테스트 |

### 보조 — 없어도 돈의 정합성은 유지되는 것
| 기술 | 맡은 역할 |
|---|---|
| Redis 8 | 결제 재전송 응답, 스케줄러 중복 실행 방지. 중복 결제·정산은 DB 제약이 막음 |
| Kafka 4 (KRaft) · Spring Kafka | 결제·주문 이벤트 알림. 멈춰도 결제는 되고 이벤트는 Outbox에 남음 |
| Prometheus · Alertmanager · Grafana | 메트릭 수집·장애 알림·대시보드 |
| Spring Security · JWT (JJWT) · springdoc-openapi | 인증·인가, API 문서 |
| React 19 · TypeScript · Vite 7 | 고객·사장님·관리자 화면 ([frontend/README.md](frontend/README.md)) |
| eGovFrame 5 · MyBatis | 별도 운영 관리 모듈 `backoffice/` — 공통코드·통계·이력 조회 ([도입 이유](docs/egovframe-adoption.md)) |

## 아키텍처

```mermaid
flowchart LR
    client([Client]) -->|Bearer JWT| sec[Spring Security<br/>JWT 필터 · URL 역할 검사]
    sec --> ctrl[Controller] --> svc[Service<br/>DB 기준 권한 재확인]
    svc --> ent[Entity<br/>상태 전이 · 수수료 규칙]
    svc --> repo[Repository<br/>JPA] --> db[(PostgreSQL)]
    sch[Scheduler<br/>매일 01:10 정산 집계] --> svc
    svc -.결제 멱등성 키.-> redis[(Redis)]
    sch -.분산 락.-> redis
    svc -.이벤트 같은 트랜잭션 저장.-> db
    pub[OutboxPublisher] -->|발행| kafka[(Kafka)] -->|수신| lsn[알림 Consumer] --> db
    lsn -.커밋 후 SSE.-> client
```

자세한 구성·요청 흐름·패키지 구조는 [프로젝트 구조](docs/architecture.md)를 참고하세요.

## 주요 기능
| 영역 | 내용 |
|---|---|
| 회원 | 회원가입·로그인, BCrypt, JWT 인증(Access 15분) + Refresh Token(HttpOnly 쿠키, DB에 해시만, 재발급마다 교체·재사용 감지 시 로그인 전체 폐기, 로그인 후 30일 절대 만료, 로그아웃), 401 만료·위조 구분(`code`), CUSTOMER / OWNER / ADMIN 역할 (가입은 CUSTOMER만, OWNER는 사장님 전환 신청 → 관리자 승인, ADMIN은 DB에서만 지정 — V17), 내 정보 조회(DB 기준 역할, OWNER는 본인 매장 id 목록), 카카오·구글 소셜 로그인(처음이면 고객 가입, 기존 회원은 로그인 후 직접 연결 — 이메일로 자동 연결하지 않음, V22), **비밀번호 찾기**(인증된 이메일로만 1회용 재설정 링크 30분 — 가입·인증 여부와 관계없이 같은 응답, 토큰은 해시만 저장·URL 조각(`#`)으로 전달, 재설정 시 모든 로그인 폐기) · **비밀번호 변경**(현재 비밀번호 확인, 지금 기기 외 로그인 폐기, 소셜 전용 회원은 첫 설정) · 이메일 등록·변경 (V23) · **이메일 소유권 인증**(가입·변경한 주소는 1회용 인증 링크 24시간을 열어야 확정, 변경 중에는 기존 주소 유지, 인증 전 주소는 선점 불가 — V24), 브라우저 호출용 CORS(허용 출처는 `CORS_ALLOWED_ORIGINS`, 자격 증명은 Refresh Token 쿠키용) |
| 매장 · 메뉴 | OWNER의 매장 생성(여러 개 가능), 메뉴 등록·수정·삭제(Soft Delete), 소유권은 `Store.isOwnedBy` 한곳에서 판단 |
| 주문 | 같은 매장의 메뉴 여러 개를 한 주문에 담음, 총액은 서버 계산, 주문 당시 메뉴 이름·단가 스냅샷, 상태는 한 단계씩만 진행(결제 → 수락 → 조리 → 배달 → 배달완료, 건너뛰면 409 — [전이도](docs/order-status.md)), 수락 전 고객 취소·사장님 거절(사유 필수, 결제 자동 취소), `Idempotency-Key`로 중복 주문 방지, 목록은 페이지 단위(`?page=`) + 주문 목록 keyset(`?afterId=`, 뒤쪽 페이지도 OFFSET처럼 앞을 다시 읽지 않음), 주문 단건 조회(결제 정보 포함, 고객 본인·점주 본인 매장) |
| 결제 | 서버가 정한 금액으로 결제, 중복 결제 방지(DB UNIQUE), `Idempotency-Key`로 재시도 시 처음 응답 재전송(Redis + 결제와 같은 트랜잭션의 DB 기록 — Redis 기록이 사라지거나 장애여도 재전송, 같은 키 다른 요청 422·새 결제는 Redis 장애 시 503), 수수료(기본 5%, 매장별 설정 가능) 스냅샷 저장, 수락 전 취소·배달 후 관리자 환불(전액·**부분 환불**, 수수료는 누적 기준 반올림으로 비율 환불 — V21), 부분 환불도 `Idempotency-Key`로 중복 방지(V35), 관리자 결제 목록·환불 화면, 본인 결제 단건 조회(현재 상태)·내 결제 목록(페이지 단위) |
| PG 결제 (#78) | 토스페이먼츠 테스트 모드(테스트 키만 허용, `live_` 키는 기동 거부): 결제창 → 서버 승인, 승인 전 금액·주문번호 대조, 결제 키 UNIQUE·토스 멱등 키로 승인 1회, 시간 초과는 조회로 확인(모르면 503 → 같은 요청 재시도), 승인 후 기록 불가 시 보상 취소. 취소·환불은 커밋 후 토스 (부분)취소 + 백오프 재시도(재시도 전 잔액 확인으로 중복 환불 방지). **가짜 PG 모드**(`TOSS_MODE=fake`)로 토스 없이 시연·장애 재현(응답 유실·PG 지연) |
| 결제 복구 · 대사 | 승인 전에 시도를 저장하고, 결과를 모르는 승인은 토스 조회로 자동 기록·취소(V32). 토스 ↔ 결제(V33), 결제 ↔ 정산(V34)을 매일 대조해 불일치를 기록. 관리자 대사 화면에서 확인·처리하며 금액은 자동으로 고치지 않음 |
| 정산 | 배달완료 시각 기준 일 정산, 스케줄러 집계(PENDING) → 관리자 확정 → 지급, 환불은 1건씩(부분 환불 포함) 다음 정산에서 차감하고 부족하면 이월, 사장님 정산 기록 조회 |
| 이벤트 · 알림 | 결제 완료·고객 취소·사장님 거절·환불·배달 완료 이벤트를 업무 데이터와 같은 트랜잭션에 저장(Transactional Outbox) → Kafka 발행(실패 시 지수 백오프 재시도, 한도 초과 FAILED), Consumer가 알림 기록 저장(`eventId` 기준 멱등성, 처리 실패는 재시도 후 DLT) → 발송기가 발송(재시도·FAILED), 내 알림 조회·읽음 처리·안 읽은 개수. FAILED 이벤트 관리자 재발행, 같은 주문 발행 순서 유지, 보관 기간 정리, 메트릭·알림 규칙. Kafka 장애여도 결제 등은 그대로 성공 |
| 실시간 주문 알림 | 결제 완료·고객 취소를 접속 중인 사장님 화면에 SSE로 전달(알림 저장 커밋 후, 사장님·매장 권한 DB 기준 재확인), 화면은 토스트·목록 자동 갱신·알림 소리, 끊기면 재연결하고 계속 실패하면 30초 주기 조회로 대체 (#76) |
| 정산 운영 | 확정·지급 처리자와 시각을 감사 이력으로 기록(처리자는 인증 정보 기준), 집계 실패를 DB에 기록하고 관리자가 누락·실패분만 재집계(기존 정산은 재계산하지 않음, 스케줄러와 동시 실행에도 매장·날짜당 1건), 여러 인스턴스 중 한 대만 스케줄러 실행(Redis 분산 락, 장애 시 건너뛰고 다음 실행에서 보충) |
| 장애 알림 | Prometheus → Alertmanager → Slack. 같은 원인은 한 메시지로 묶고, 해결되면 해결 메시지도 전송 ([알림을 고른 이유](#무엇을-알리고-왜-그-지표인가)) |

## 문제 해결 사례
각 사례는 문제 → 결정 → 검증 순서로 정리했고, 측정 방법·전체 수치는 링크한 문서에 있습니다.

### 1. 주문 목록: 전체 조회 16초 → keyset 페이징 17.6ms (#40, #54)
- **문제**: 목록 API가 전체 행을 한 번에 반환하고 주문 항목을 건마다 조회(N+1). 주문 30만 건에서 점주 주문 목록 평균 15,982ms, 1.1 req/s
- **결정**
  - `Slice`(size + 1건 조회)로 페이징해 매번 실행되는 count 쿼리를 없애고, 주문 항목은 `IN` 일괄 조회로 쿼리 3번 고정
  - 인덱스는 EXPLAIN 근거가 있는 `(user_id, id)`·`(store_id, id)`만 추가. 값을 직접 넣은 EXPLAIN에서는 문제가 안 보여 `PREPARE` + generic plan으로 실제 조건을 재현
  - 남은 병목(점주 전체 주문 OFFSET 뒤쪽 페이지)에만 `?afterId=` keyset 페이징 추가, 기존 `?page=`는 유지
- **검증** (k6, 동시 사용자 20명)

  | 요청 | 개선 전 | 개선 후 |
  |---|---|---|
  | 점주 주문 목록 (전체 → 첫 페이지) | 15,982ms · 1.1 req/s | 19.0ms · 1,028 req/s |
  | 고객 주문 목록 (전체 → 첫 페이지) | 1,205ms · 16 req/s | 18.0ms · 1,082 req/s |
  | 점주 마지막 페이지 (OFFSET → keyset) | 426ms · 47 req/s | 17.6ms · 1,111 req/s |

- **측정 시점**: id 순서로 정렬하던 때의 값. 이후 목록을 최신순으로 바꾸며 정렬이 `(주문 시각, id)`가 되고 인덱스도 교체했지만(V25) 재측정하지 않음. 점주 전체 주문 keyset은 PK 순서로 읽던 이점이 없어져 더 느릴 수 있음

- **한계**: keyset은 임의 페이지 이동 불가, 정렬을 바꿀 때마다 `(정렬 컬럼, id)` 복합 조건·인덱스 필요
- 문서: [성능 개선](docs/performance.md) 4·5·9·12장

### 2. 정산: 확정된 기록을 고치지 않고 환불 차감·이월 (#30, #39)
- **문제**: 배달완료 후 환불이 생기면 이미 만들어진(또는 지급된) 정산과 어긋남. 기존 정산을 수정하면 지급 기록과 감사 근거가 사라짐
- **결정**
  - 정산 기준 시점은 배달완료 시각(일 정산 D+1, Asia/Seoul)
  - 기존 정산 행은 UPDATE하지 않고 상태 전이(PENDING → 확정 → 지급)만 허용. 환불은 이후 처음 집계되는 정산에서 차감하고, 모자라면 다음 정산으로 이월
  - 수수료는 결제 시점에 원 단위 HALF_UP으로 한 번만 반올림, 정산액 = 결제액 − 수수료 → 1원 오차 없음
  - 중복 차감은 매장 행 잠금 + `settlement_refunds.payment_id`·`settlement_carryovers.from_settlement_id` UNIQUE로 이중 방어
  - 확정·지급 처리자와 시각은 감사 이력으로, 집계 실패는 DB에 기록해 관리자가 누락분만 재집계
- **검증**: 회계 항등식 `Σ지급액 = Σ판매 정산액 − Σ환불 정산액 + 미차감 이월분`을 `PaymentRefundIntegrationTest`로 고정, 날짜 역순·동시 집계에서도 총 지급액 동일
- 문서: [정산 기준](docs/settlement-policy.md) 9·10장, [금액 처리 정책](docs/money-policy.md)

### 3. Redis: 보조 수단으로만 쓰는 결제 멱등성·분산 락 (#41)
- **문제**: 클라이언트 재시도로 같은 결제 요청이 두 번 오거나, 여러 인스턴스의 정산 스케줄러가 동시에 실행될 수 있음
- **결정**
  - 최종 방어는 DB 제약(주문당 결제 UNIQUE, 매장·날짜당 정산 UNIQUE). Redis는 응답 재전송과 불필요한 중복 실행을 줄이는 보조 수단
  - `Idempotency-Key` 결제는 같은 키에 처음 응답을 재전송, 같은 키에 다른 요청은 422
  - 멱등성 키를 결제와 같은 트랜잭션에서 DB(`payment_idempotency_keys`)에도 기록 → Redis 기록이 사라져도 재전송
  - Redis 장애 시 데이터를 바꾸는 쪽으로 진행하지 않음: 키 있는 새 결제는 503, 스케줄러는 건너뛰고 다음 실행에서 보충
- **검증**: Testcontainers Redis로 재전송·동시 요청·Redis 장애 테스트 (`PaymentIdempotencyIntegrationTest`, `PaymentIdempotencyRedisFailureTest`, `SettlementSchedulerLockTest`)
- 문서: [프로젝트 구조](docs/architecture.md) Redis 장

### 4. Kafka: Transactional Outbox와 DLT 재처리 (#42, #52)
- **문제**: 업무 트랜잭션 안에서 Kafka로 바로 보내면 롤백된 결제의 이벤트가 나가거나, 커밋 후 전송 실패로 이벤트가 유실됨. Kafka가 느리면 결제도 느려짐
- **결정**
  - 업무 트랜잭션은 `outbox_events`에 INSERT만 (`Propagation.MANDATORY`로 트랜잭션 밖 호출 차단), 발행은 별도 Publisher
  - 여러 인스턴스는 `FOR UPDATE SKIP LOCKED`로 나눠 발행, 실패는 지수 백오프 후 10회 초과 시 FAILED (관리자 재발행 API)
  - 발행은 최소 한 번 → Consumer가 `consumed_events`에 `ON CONFLICT DO NOTHING`으로 멱등 처리
  - 처리 실패는 1초×3회 재시도 후 DLT, 형식 오류는 즉시 DLT. 원인 해결 후 되돌리는 DLT 재처리 CLI(종료 코드 0/1/2)
  - DLT 적재 카운터가 전송 성공 전에 증가해 과다 집계되던 문제를 전송 성공 후 증가로 수정
- **구현 중 발견한 문제**
  - Spring Kafka 4에서 DLT 기본 이름이 `{topic}-dlt`로 바뀌어 다른 토픽으로 감 → 보낼 토픽을 직접 지정
  - Kafka 접속 불가 시 건마다 5초씩 멈춰 행 잠금을 수백 초 쥐고 있음 → 첫 전송 실패 시 그 주기 중단
  - DLT 조회만으로 브로커가 파티션 1개짜리 DLT를 자동 생성 → `allow.auto.create.topics=false`
- **검증**: 실제 Kafka 컨테이너로 원자성·중복 수신·DLT·재처리 테스트. 로컬 수동 검증에서 DB 장애 → DLT 적재 126.6초, 재처리 후 약 70ms 뒤 알림 저장
- 문서: [Kafka Outbox · 알림 이벤트](docs/kafka-outbox.md) 2·3·7장

### 5. 실시간 주문 알림: SSE 연결이 DB 커넥션을 쥐고 있던 문제 (#76)
- **문제**: 결제 완료를 접속 중인 사장님 화면에 바로 알리려고 SSE를 붙였더니, 연결이 열려 있는 동안 **연결 수만큼 DB 커넥션이 점유**됨 (풀 20 → 사장님 20명이면 다른 API가 모두 대기)
- **원인**: Spring Boot 기본 open-in-view는 요청 단위 EntityManager를 응답이 끝날 때 닫고, Spring의 Hibernate 설정(`DELAYED_ACQUISITION_AND_HOLD`)은 한 번 얻은 커넥션을 그때까지 유지함. SSE 응답은 최대 10분 동안 끝나지 않음
- **시도 → 실패**: 권한 확인을 `REQUIRES_NEW`로 분리 — open-in-view EntityManager는 "진행 중 트랜잭션"이 아니어서 새 트랜잭션도 같은 EntityManager를 씀. 통합 테스트에서 열린 SSE 4개 = 활성 커넥션 4개로 확인
- **결정**: `spring.jpa.open-in-view=false`로 기본 등록을 끄고 같은 인터셉터를 **SSE 경로만 빼고** 다시 등록(이후 토스 승인 경로도 제외 — 8번 사례) → 다른 API 동작은 그대로
- **같이 정한 것**
  - 알림 저장 **커밋 후** 전송, 전용 스레드·대기열(Kafka 소비 스레드를 막지 않음), 이벤트는 "목록을 다시 받으라"는 신호로만 사용
  - 토큰을 URL에 넣지 않도록 `EventSource` 대신 fetch 스트림, 연결 10분 만료(Access 15분보다 짧게 → 재연결 때 권한 재확인)
  - 끊기면 백오프 재연결, 연속 3번 실패하면 30초 주기 조회로 대체
- **구현 중 발견한 문제**: `Accept: text/event-stream` 요청의 403·404가 오류 JSON 협상 실패로 500이 됨 → 오류 응답 Content-Type 고정. 열린 SSE 때문에 graceful shutdown이 30초 제한을 다 기다림 → 웹 서버 종료 전에 연결 정리(0.1초)
- **검증**: 실제 서버(임의 포트) 통합 테스트로 연결 유지 중 활성 커넥션 0. 로컬 compose(Kafka 경유)에서 결제 → 사장님 화면 이벤트 2.3초, SSE 3개 유지 중 Prometheus `hikaricp_connections_active` 0
- 문서: [프로젝트 구조](docs/architecture.md) 실시간 주문 알림 장, [로컬 확인 가이드](docs/local-verification.md) 6장

### 6. PG 결제: 결과를 모르는 승인·취소에서 돈이 두 번 움직이지 않게 (#78)
- **문제**: 토스 승인·취소가 시간 초과되면 실제로 처리됐는지 모름. 실패로 보고 결제창을 다시 열면 이중 결제, 취소를 다시 보내면 (부분 취소는) 이중 환불. 외부 응답을 기다리며 주문 행 잠금을 쥐면 수락·취소가 막힘
- **결정**
  - 금액·주문번호·주문 상태를 승인 **전에** 대조 → 맞지 않으면 토스 승인을 호출하지 않음 (인증만 된 결제는 10분 뒤 만료, 청구 없음)
  - 승인 호출은 트랜잭션 밖, 앞뒤 확인·기록만 짧은 트랜잭션. 기다리는 사이 주문이 바뀌어 기록할 수 없으면 보상 취소
  - 결과 불명은 실패로 단정하지 않음: 조회 API로 확인 → 그래도 모르면 503 `PG_RESULT_UNKNOWN`, 화면은 결제창 대신 **같은 요청**만 재시도 (토스 멱등 키 `confirm-{paymentKey}` + `pg_payment_key` UNIQUE)
  - 재시도 없이 고객이 떠나거나 서버가 죽는 경우까지: 승인 **전에** 시도를 저장(`payment_attempts`)하고 주기 작업이 토스 조회로 결론을 냄. 결제 기록과 보상 취소가 같은 시도 행을 잠그고 판단해 둘 중 하나만 일어남
  - 취소는 DB 확정 후 `pg_cancel_requests`에 기록(Outbox와 같은 방식) → 커밋 후 호출·백오프 재시도. 부분 취소는 재시도 전 토스 잔액을 조회해 목표 잔액 이하면 다시 보내지 않고, 같은 결제의 취소는 순서대로 하나씩
  - 토스 멱등 키는 오류 응답도 15일간 재전송 → 취소는 시도마다 키를 바꾸고, 중복은 잔액 확인이 막음
- **검증**: 가짜 PG(`FakeTossPaymentsClient`)·Mockito로 응답 유실·PG 지연·승인 중 주문 취소·취소 시간 초과를 재현 (`TossPaymentIntegrationTest` 24건, `FakeTossPaymentIntegrationTest`)
- **실제 테스트 키에서 찾은 버그**: 결제창을 닫으면 "네트워크 오류"로 안내. 토스 SDK는 실패 주소로 이동하지 않고 오류를 던지는데, 가짜 결제창은 실패 주소로 이동해서 드러나지 않았음 → SDK 오류를 구분해 "결제되지 않았습니다"로 안내
- 문서: [API 명세](docs/api.md) 토스페이먼츠 결제 장, [프로젝트 구조](docs/architecture.md) 토스페이먼츠 장

### 7. Redis 장애 시 503이 1초가 아니라 4~9초 걸림 — DNS 조회 (#78 브랜치)
- **문제**: Redis 명령·연결 타임아웃을 1초로 뒀는데, compose에서 Redis 컨테이너를 내리면 키 있는 결제의 503이 3.9~9.5초 (local jar는 1초)
- **원인 찾기**: 앱 컨테이너에서 `getent hosts redis`가 Redis 정상 18ms / 중단 3.9초 → 이름 조회가 범인. 로그 스택에서 Lettuce가 JVM이 아닌 Netty 자체 DNS 조회기(`netty-resolver-dns`)를 쓰는 것 확인. 멈춘 컨테이너 이름은 Docker 내장 DNS가 호스트 DNS로 넘겨 NXDOMAIN까지 약 4초, `connect-timeout`은 TCP 연결에만 적용
- **조치**: Lettuce `ClientResources`의 DNS 조회기를 질의 상한 = `connect-timeout`(1초)으로 교체 (`config.RedisClientConfig`)
- **결과**: compose 실측 3회 모두 **1.02~1.04초**
- 문서: [로컬 확인 가이드](docs/local-verification.md) 2-5, [프로젝트 구조](docs/architecture.md) Redis 장

### 8. 토스가 느려지면 앱 전체가 멈추던 문제 — 장애 실험에서 발견
- **문제**: 결제 20건을 동시에 보냈는데 토스에는 10건만 도착. 10은 DB 커넥션 풀 크기. 토스가 2초 느릴 때 결제와 상관없는 매장 조회가 최대 8.3초 걸림
- **원인**: 승인 호출을 트랜잭션 밖으로 뺐지만, 요청 단위 EntityManager(open-in-view)가 첫 조회의 커넥션을 응답 끝까지 쥐고 있었음. 5번 사례와 같은 원인이 다른 경로에 남아 있던 것. 주문 취소도 커밋 후 콜백에서 토스를 부르며 커넥션을 쥠
- **결정**: 승인 경로를 open-in-view에서 제외하고 앞뒤 조회만 짧은 트랜잭션으로. 취소의 즉시 시도는 전용 스레드로 옮기고, 넘치면 기존 주기 작업이 처리
- **검증** (동시 결제 40건)

  | | 수정 전 | 수정 후 |
  |---|---|---|
  | 토스에 동시에 도착한 승인 | 10건 | 40건 |
  | 그동안 매장 조회 최대 응답 | 8,319ms | 85ms |

  토스를 기다리는 동안 사용 중인 커넥션이 0인지 확인하는 테스트로 재발 방지
- 문서: [결제 장애 실험](docs/payment-chaos.md) 4장

### 9. 정산 대사가 찾은 버그: 당일 부분 환불하면 판매가 정산에서 사라짐
- **문제**: 10,000원 판매에 당일 2,000원을 환불하면 매장에 7,600원을 줘야 하는데 지급 0원, 환불분 1,900원은 다음 정산으로 이월
- **원인**: 부분 환불 상태(`PARTIALLY_REFUNDED`)를 추가하면서 정산 집계 조건에 넣지 않음. 회계 항등식 테스트에도 이 조합이 없었음
- **결정**: 정산 대사는 집계 조회를 **일부러 공유하지 않고** 결제·환불 원장에서 다시 계산 — 같은 코드를 쓰면 같은 버그로 "일치"가 나옴. 이미 만들어진 정산은 고치지 않고 불일치로 남겨 사람이 처리
- **검증**: 수정 전 실패하는 회귀 테스트(`PartialRefundIntegrationTest`), 대사 통합 테스트
- 문서: [정산 기준](docs/settlement-policy.md) 11·12장

## 문서
| 문서 | 내용 |
|---|---|
| [프로젝트 구조](docs/architecture.md) | 아키텍처·주문~정산 흐름 다이어그램, 패키지 구조, Redis 키·TTL·장애 시 동작, Kafka·Outbox 보장 범위·장애 시 동작, 실시간 주문 알림(SSE)·open-in-view 제외, 요청 처리 흐름, 테스트 |
| [Kafka Outbox · 알림 이벤트](docs/kafka-outbox.md) | Transactional Outbox 도입 배경·설계 결정, 구현 중 발견한 문제, 검증 결과, 후속 과제 (#42) |
| [로컬 확인 가이드](docs/local-verification.md) | Redis·Kafka 동작을 자동 테스트와 로컬 실행으로 확인하는 절차 (멱등성 재전송·장애, Outbox 발행·재발행·DLT, DLT 재처리 CLI, 메트릭), 주문 목록 keyset·prod 프로필·DB 타임아웃 확인 (#54), CORS 확인 (#61), Slack 알림 발송 확인 (#69), 실시간 주문 알림 compose 확인 (#76), 토스 결제·가짜 PG·부분 환불 확인 (#78), 소셜 로그인 (V22), 비밀번호 찾기·변경·이메일 인증·데모 데이터 (#90) |
| [API 명세](docs/api.md) | API 목록, 주문 상태 흐름, API별 요청·응답·에러 코드, 토스페이먼츠 결제·부분 환불 (#78) |
| [주문 상태 전이도](docs/order-status.md) | 주문·결제 상태 그림, 전이마다 바뀌는 결제·알림, 동시 요청 결과, 상태 추가 시 고칠 곳 |
| [ERD](docs/erd.md) | ERD 다이어그램, 테이블 간 관계 |
| [데이터베이스](docs/database.md) | Flyway 마이그레이션, 테이블 상세·제약조건, 시간대, 결제 연관관계 |
| [금액 처리 정책](docs/money-policy.md) | 금액 타입, 수수료 계산·반올림, 공통·매장별 수수료율, 부분 환불 수수료 (V21) |
| [정산 기준](docs/settlement-policy.md) | 정산 기간 기준, 집계·확정·지급, 결제 취소·환불과 이월, 감사 이력과 누락·실패분 재집계 |
| [결제 장애 실험](docs/payment-chaos.md) | 토스 응답 유실·중단·앱 강제 종료·지연을 넣고 금액을 1건씩 대조한 방법과 결과, 실험이 찾은 커넥션 점유 문제 |
| [성능 개선](docs/performance.md) | 목록 API 페이지네이션·N+1 제거·인덱스 근거(EXPLAIN), k6 부하 테스트 개선 전후 비교, 점주 주문 keyset 페이징(#54), 내 결제 목록·정산 내역 EXPLAIN ANALYZE 실측, 주문·결제 쓰기 경로 부하·멱등성 동시 요청·병목 분석(#68) |
| [운영 프로필](docs/operations.md) | prod 프로필 설정 근거, Swagger·Actuator 노출 정책, 필수 환경변수 점검, 커넥션 풀·DB 타임아웃, 검증 (#54), CORS 설정 근거 (#61), 무료 배포(Render·Neon·Upstash·Vercel)·데모 데이터·재설정 메일(Brevo) (9장) |
| [트러블슈팅](docs/troubleshooting.md) | 증상별 원인과 해결 (기동·로그인·결제·알림·체험 배포·개발) |
| [코드 리뷰 체크리스트](docs/review-checklist.md) | 커밋 전 스스로 확인할 항목 |
| [질문 · 피드백 요청](docs/review-questions.md) | 과제 리뷰 때 받고 싶은 피드백 |

## 실행 · 테스트

### 환경변수
루트의 `.env.example`을 `.env`로 복사해 값을 채움 (`.env`는 git 제외). local 프로필과 docker-compose가 같은 파일을 읽음

| 변수 | 필수 | 설명 |
|---|---|---|
| `DB_USERNAME`, `DB_PASSWORD` | O | DB 계정 (docker-compose는 이 값으로 PostgreSQL 계정도 생성) |
| `JWT_SECRET` | O | JWT 서명 키, Base64 인코딩된 256비트 이상 (`openssl rand -base64 32`). 기본값 없음 → 없으면 기동 실패 |
| `DB_URL` | dev·prod | JDBC URL. docker-compose가 자동 지정 |
| `REDIS_HOST` | prod | Redis 주소 (local 기본 `localhost`, compose는 `redis` 자동 지정). prod는 기본값 없음 |
| `MANAGEMENT_PORT` | - | prod의 Actuator 관리 포트 (기본 8081, 외부에 공개하지 않음) |
| `REDIS_PORT` | local | 이 프로젝트 전용 Redis 포트 (`.env.example`: `6380`). local은 `localhost:REDIS_PORT`로 접속하고, compose는 이 포트로 `redis` 컨테이너를 127.0.0.1에 엶 (앱 컨테이너는 `redis:6379`로 접속). 미지정 시 local 기본값은 6379 → 다른 프로젝트 Redis와 섞일 수 있으니 지정 권장. Redis가 없어도 기동되며 `Idempotency-Key` 결제는 503, 정산 스케줄러는 실행을 건너뜀 |
| `KAFKA_PORT` | - | compose가 Kafka를 127.0.0.1에 여는 포트 (기본 9094, local 실행의 기본 접속 주소 `localhost:9094`). 9092는 다른 프로젝트 Kafka와 겹칠 수 있어 사용하지 않음 |
| `CORS_ALLOWED_ORIGINS` | prod | 브라우저에서 API를 호출할 프론트엔드 출처(쉼표 구분, `scheme://host[:port]`). local·dev 기본 `http://localhost:5173,http://localhost:3000`, 와일드카드·경로·끝 슬래시는 기동 실패 — [운영 프로필 7장](docs/operations.md) |
| `KAFKA_BOOTSTRAP_SERVERS` | prod | Kafka 주소 (local 기본 `localhost:9094`, compose는 `kafka:9092` 자동 지정). Kafka가 없어도 기동·업무 처리는 되고 이벤트는 회복 후 발행 |
| `NOTIFICATION_SENDER` · `SLACK_WEBHOOK_URL` | slack일 때 | 알림 발송 채널 `log`(기본) / `slack`(운영 채널 1곳으로 보내는 데모). `slack`이면 Incoming Webhook URL 필수(없으면 기동 실패), URL은 `.env`에만 — [구조 문서 Kafka 장 "Slack 발송"](docs/architecture.md) |
| `TOSS_CLIENT_KEY` · `TOSS_SECRET_KEY` | - | 토스페이먼츠 **테스트** 키(`test_ck_`·`test_sk_`, 개발자센터 체험 상점의 "API 개별 연동 키". 결제위젯 키 `test_gck_`는 쓸 수 없음). 둘 다 넣거나 둘 다 비움, `live_` 키는 기동 실패. 없으면 모의 결제 — [API 명세](docs/api.md) 토스페이먼츠 결제 |
| `TOSS_MODE` | - | `real`(기본, 토스 테스트 서버) / `fake`(토스에 접속하지 않는 가짜 PG, 키 불필요, prod 기동 실패) |
| `APP_PORT` | - | docker-compose에서 호스트에 여는 포트 (기본 8080) |
| `BACKOFFICE_DB_PASSWORD` | web 프로필 | `docker compose --profile web`의 backoffice 전용 DB 계정 비밀번호 (`DB_PASSWORD`와 다른 값) |
| `WEB_PORT` | - | 그 프로필에서 화면을 여는 포트 (기본 8088, 127.0.0.1만) |
| `DB_PORT` | - | docker-compose가 PostgreSQL을 호스트(127.0.0.1)에 여는 포트 (기본 5432) |
| `DB_POOL_SIZE` · `DB_LOCK_TIMEOUT` · `DB_STATEMENT_TIMEOUT` | - | 커넥션 풀 크기(기본 10), 잠금 대기(기본 5s)·문장 실행(기본 30s) 타임아웃 — [운영 프로필 6장](docs/operations.md) |
| `GRAFANA_ADMIN_PASSWORD` | monitoring | Grafana admin 비밀번호. `--profile monitoring`에서 필수 (빈 값·`admin`이면 Grafana만 기동 실패) |
| `ALERTMANAGER_SLACK_WEBHOOK_URL` | - | 장애 알림을 받을 Slack 웹훅 (monitoring 프로필). 비우면 http://localhost:9093 에서만 확인. 고객·사장님 알림용 `SLACK_WEBHOOK_URL`과 별개 |
| `MAIL_SENDER` | - | 비밀번호 찾기·이메일 인증 메일 (V23·V24): `log`(기본, 링크를 앱 로그로) / `brevo`(실제 발송) / `none`(끔 → 비밀번호 찾기·이메일 등록 503). prod 기본 `none`, prod에서 `log`는 기동 실패 |
| `BREVO_API_KEY` · `MAIL_FROM_ADDRESS` · `PASSWORD_RESET_URL` · `EMAIL_VERIFICATION_URL` | brevo일 때 | Brevo API 키, Brevo에서 인증한 발신 주소, 메일 링크가 여는 프론트 화면(기본 `http://localhost:5173/password-reset`, `.../email-verification` — V24) — [운영 프로필 9-7](docs/operations.md) |
| `DEMO_DATA_ENABLED` · `DEMO_PASSWORD` · `DEMO_ADMIN_PASSWORD` | - | 기동 시 데모 회원·매장·메뉴·주문·지난 3일 정산을 한 번만 생성 (기본 꺼짐), 로그인 화면 체험하기 버튼(관리자는 비밀번호 없이 데모 데이터만). 공개 계정 비밀번호 / 비공개 관리자 비밀번호(선택. 직접 정하는 8자 이상 값, 기본값 없음. 계정이 생긴 뒤 바꿔도 반영 안 됨) — [운영 프로필 9-6](docs/operations.md) |

### 프로필
| 프로필 | 용도 | DB | 설정 파일 |
|---|---|---|---|
| `local` (기본) | bootRun·IDE 실행, SQL 로그 출력 | `localhost:5432/delivery` | `application-local.yml` |
| `dev` | docker-compose 실행 | `DB_URL` (compose의 `db` 컨테이너) | `application-dev.yml` |
| `test` | `./gradlew test`에서 자동 활성화, 테스트 전용 JWT 키 | Testcontainers | `src/test/resources/application-test.yml` |
| `prod` | 운영 배포 (`SPRING_PROFILES_ACTIVE=prod`). 접속 정보·비밀 값 환경변수 필수(없으면 기동 실패), Swagger 끔, Actuator는 관리 포트(8081)에 health·prometheus만 — [운영 프로필](docs/operations.md) | `DB_URL` | `application-prod.yml` |
| `dlt-reprocess` | DLT 재처리 CLI (실행 환경 프로필과 함께 켬, HTTP 포트 없음) | 함께 켠 프로필 기준 | `application-dlt-reprocess.yml` |

### 실행
```bash
# 1) Docker Compose — 애플리케이션 + PostgreSQL 18 + Redis + Kafka (http://localhost:8080)
docker compose up --build -d
docker compose down          # 종료 (DB 데이터 유지, 삭제하려면 -v)

# 1-1) 모니터링 포함 — Prometheus(http://localhost:9090) + Alertmanager(http://localhost:9093) + Grafana(http://localhost:3000, admin / GRAFANA_ADMIN_PASSWORD)
#      .env에 GRAFANA_ADMIN_PASSWORD 필수 (없거나 admin이면 Grafana만 기동 실패, 기본 up에는 영향 없음)
docker compose --profile monitoring up --build -d
#      대시보드: Grafana → Delivery 폴더 → Delivery App (HTTP·DB, Outbox·Kafka, 알림 발송, Redis, 정산 스케줄러, 결제·대사), 알림 규칙 상태: http://localhost:9090/alerts

# 1-2) 화면 + 운영 관리 모듈까지 한 주소로 — Nginx (http://localhost:8088, WEB_PORT)
#      .env에 BACKOFFICE_DB_PASSWORD 필수. 전용 DB 계정(delivery_backoffice) 생성·권한 부여는 자동
docker compose --profile web up --build -d
docker compose --profile web down   # 종료할 때도 프로필을 지정해야 화면·backoffice까지 내려감

# 2) 직접 실행 (local) — localhost:5432에 delivery DB, localhost:REDIS_PORT(6380)에 Redis가 있어야 함
docker compose up -d redis   # 이 프로젝트 전용 Redis (127.0.0.1:6380)
docker compose up -d kafka   # 이벤트 발행·알림용 Kafka (127.0.0.1:9094) — 없어도 기동되며 이벤트는 쌓였다가 발행
./gradlew bootRun

# 테스트 — Docker 실행 중이어야 함 (로컬 DB·환경변수 불필요)
./gradlew test

# 3) 프론트엔드 — http://localhost:5173 (백엔드 CORS 기본 허용 출처), API 주소는 frontend/.env의 VITE_API_BASE_URL
cd frontend && npm install && npm run dev
```
- compose의 DB는 `127.0.0.1:5432`(`DB_PORT`)로만 열림 — local 실행이 접속하는 주소이고, 같은 네트워크의 다른 기기에서는 접속할 수 없음
- compose의 DB 계정은 `db-data` 볼륨이 처음 생성될 때만 만들어짐 → `.env`의 DB 계정을 바꿨다면 `docker compose down -v`로 볼륨을 지우고 다시 실행
- compose의 Redis는 이 프로젝트 전용 포트 `127.0.0.1:6380`(`REDIS_PORT`) — 6379는 다른 프로젝트 Redis와 겹칠 수 있어 사용하지 않음. AOF + `redis-data` 볼륨으로 재시작해도 멱등성 기록 유지 (`down -v`면 함께 삭제)
- API 문서: local·dev 프로필에서 http://localhost:8080/swagger-ui.html (기본 설정은 비활성)
- 운영 배포는 `SPRING_PROFILES_ACTIVE=prod` — 필수 환경변수·노출 정책은 [운영 프로필](docs/operations.md)
- 헬스체크 `GET /actuator/health`, 메트릭 `GET /actuator/prometheus`(local은 8080, dev는 호스트에 열지 않는 8081 관리 포트)
- 모든 응답에 `X-Trace-Id` 헤더가 붙고, 같은 값이 서버 로그 각 줄(`[traceId]`)과 에러 응답 `traceId`에 들어감
- CI: GitHub Actions가 main 대상 PR·push에서 경로별로 실행 — 백엔드(`src/**`·gradle 파일)는 `ci.yml`의 `./gradlew build`(전체 테스트 포함), 프론트엔드(`frontend/**`)는 `frontend.yml`의 `npm ci`·`npm test`·`npm run build`, 운영 관리 모듈(`backoffice/**`·DB 마이그레이션)은 `backoffice.yml`의 `./mvnw package`(전체 테스트 포함). 세 곳 모두 Docker 이미지 빌드도 함께 확인(레지스트리에는 올리지 않음). 알림 설정(`monitoring/**`)은 `monitoring.yml`이 규칙 문법·규칙 테스트·Alertmanager 설정을 확인

## 후속 개선 사항
배경과 상세는 [프로젝트 구조](docs/architecture.md)의 Redis·Kafka 장 "후속 개선" 참고

### Redis
- ~~Redis 장애 전용 메트릭 및 알림 체계 추가~~ → `redis.failures` 등 메트릭 + `monitoring/alerts.yml`
- ~~DB 기반 멱등성 기록~~ → `payment_idempotency_keys`(V14)
- ~~결제 단건 조회 API~~ → `GET /api/payments/{id}` (재전송 전 현재 결제 상태 확인, #53)
- ~~정산 분산 락 TTL 실측~~ → 집계 소요 시간 게이지 + TTL 50% 초과 알림
- ~~Redis·Outbox·알림 대시보드, 알림 규칙 발생 확인~~ → Grafana 패널 18개 + 장애 재현으로 규칙 4개 firing 확인 (#67, [로컬 확인 가이드 5장](docs/local-verification.md#5-모니터링--대시보드--알림-규칙-발생-67))
- Redis 고가용성 및 장애 복구 전략 검토

### Kafka
- ~~FAILED 이벤트 재발행~~ → 관리자 재발행 API
- ~~DLT 재처리~~ → CLI(`dlt-reprocess` 프로필, 전체·파티션/오프셋 지정, 진행 위치 기록·분산 락) (#52)
- ~~Outbox 및 Consumer 처리 기록 보관·삭제 정책~~ → `RetentionCleaner`
- ~~발행 대기 건수, 실패 건수, DLT, Consumer lag 모니터링~~ → 메트릭 + 알림 규칙 + Alertmanager
- ~~이벤트 순서 보장~~ → 같은 주문의 앞 이벤트가 대기 중이면 뒤 이벤트를 발행하지 않음
- ~~알림 조회 API·발송~~ → `GET /api/notifications`, 발송기(로그) / 실제 이메일·SMS·푸시 채널 연동은 남음

### 실시간 알림 (#76)
- 서버 여러 대: 연결이 각 서버 메모리에만 있어 알림을 저장한 인스턴스와 연결된 인스턴스가 다르면 전달 안 됨 → Redis Pub/Sub로 모든 인스턴스에 브로드캐스트 ([프로젝트 구조](docs/architecture.md) 실시간 주문 알림 장)
- Kafka 정지 시 연결은 살아 있어 화면이 '실시간 연결됨'으로 보임 → 필요하면 live 상태에서도 긴 주기 조회

### PG 결제 · 부분 환불 (#78)
- ~~승인 결과를 모른 채 고객이 떠난 결제~~ → 승인 전 시도 저장 + 토스 조회로 자동 기록·취소(`payment_attempts`, V32)
- ~~결제 메트릭·장애 알림·장애 실험~~ → 토스 호출·승인 결과 메트릭, Alertmanager → Slack, [결제 장애 실험](docs/payment-chaos.md)
- ~~실제 토스 테스트 키로 결제 확인~~ → 승인·취소·부분 환불 확인 (2026-12-27)
- ~~장애 알림의 실제 Slack 채널 수신 확인~~ → 장애·해결 알림 수신 확인 (2026-12-28, [로컬 확인 가이드](docs/local-verification.md) 15장)
- ~~토스 일 대사~~ → 토스 거래와 내부 결제·취소를 매일 1건씩 비교, 불일치 기록·알림, 실제 토스 테스트 거래로 확인(2026-12-28) (V33, [정산 기준](docs/settlement-policy.md) 11장)
- ~~불일치 관리자 화면, 결제 합계와 정산 합계 대사~~ → 원장으로 정산을 다시 계산해 비교, 관리자 대사 화면 (V34, [정산 기준](docs/settlement-policy.md) 12장). 대사를 만들다 부분 환불 결제의 판매가 정산에서 빠지는 버그를 찾아 수정
- ~~관리자 부분 환불 화면~~ → 결제 목록·환불 화면, 부분 환불 멱등 키 (V35, [API 명세](docs/api.md))
- 고객 화면의 토스 환불 진행 상태(`pg_cancel_requests`) 표시
- 가짜 PG는 메모리 보관·인스턴스 1대 기준 (시연·테스트 전용)

### 성능 · 운영 (#54)
- ~~점주 전체 주문 뒤쪽 페이지 병목~~ → 주문 목록 keyset 페이징(`?afterId=`), 마지막 페이지 평균 426ms → 17.6ms(V25 전 측정) ([성능 개선](docs/performance.md) 9장)
- 최신순 정렬(V25) 뒤 목록 성능 재측정 ([성능 개선](docs/performance.md) 12장)
- ~~운영 프로필~~ → `prod` 프로필: 필수 환경변수 점검, Swagger 비활성, Actuator 관리 포트 분리·최소 노출 ([운영 프로필](docs/operations.md))
- ~~DB 대기 상한~~ → 커넥션 풀 10·커넥션 대기 10초·`lock_timeout` 5s·`statement_timeout` 30s, 초과 시 503 ([운영 프로필](docs/operations.md) 6장)
- ~~CORS~~ → 허용 출처는 환경변수로만, prod는 필수 (#61). 배포된 화면(Vercel → Render)에서 확인 ([운영 프로필](docs/operations.md) 7장)
- ~~prod 필수 값 점검 순서~~ → 빈 생성 전(`EnvironmentPostProcessor`) 검사로 바꿔 `DB_URL` 누락 시에도 빠진 변수 목록 전체를 출력 (#61)
- 내 결제 목록: 결제가 많은 고객의 뒤쪽 페이지는 값을 넣은 계획이 결제 전체를 읽음(결제 11만 건에서 약 50ms, generic plan은 5.9ms) → 결제가 더 쌓이면 `payments.user_id` + `(user_id, id)` 인덱스 또는 주문 id 정렬 ([성능 개선](docs/performance.md) 10장)
- 배포 환경 확정 후: 프록시 헤더·TLS·JVM 옵션, 실제 트래픽 기준 풀 크기·타임아웃 조정

### 회원 (#90)
- ~~이메일 소유 확인 메일~~ → 인증 링크를 열어야 주소가 확정되고, 인증 전 주소는 다른 회원의 등록을 막지 않음 (V24)
- 만료된 비밀번호 재설정 토큰 정리 (`RetentionCleaner`에 추가), IP 단위 요청 제한
- 비밀번호 변경·재설정 뒤 이미 발급된 Access Token은 만료(최대 15분)까지 유효 — 로그아웃과 같은 한계
