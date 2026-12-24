# 트러블슈팅

증상으로 찾아 원인과 해결을 보는 문서. 실제로 겪었거나 코드·테스트로 확인한 것만 적는다.
설계 과정에서 푼 문제(성능·정산·Kafka·SSE 등)는 [README 문제 해결 사례](../README.md#문제-해결-사례)에 있다.

## 먼저 할 일

1. 화면의 **문의 코드** 또는 응답의 `traceId`를 확인한다
2. 서버 로그에서 그 값을 찾는다. 같은 요청의 로그와 예외가 모두 이 값으로 묶인다
3. 응답의 `code`를 [API 명세 공통 사항](api.md#공통-사항)에서 찾는다

## 기동

| 증상 | 원인 | 해결 |
|---|---|---|
| `JWT_SECRET`을 찾지 못해 앱이 뜨지 않음 | 기본값이 일부러 없음 | `.env.example`을 복사해 `.env`에 지정 |
| `prod 프로필 설정 오류 — 필수 환경변수가 없습니다: …` | `ProdProfileGuard` 점검. 이름만 나오고 값은 찍히지 않음 | 메시지의 변수를 채움. 목록은 [운영 프로필](operations.md) 2장 |
| `backoffice`: `DB 스키마 버전이 낮습니다. 필요: V…, 현재: V…` | 마이그레이션은 기존 앱만 실행함 | 기존 앱을 먼저 최신 코드로 기동 |
| Compose `web`: `BACKOFFICE_DB_PASSWORD를 .env에 지정하세요` | 전용 DB 계정 비밀번호가 없음 | `.env`에 추가 (`DB_PASSWORD`와 다른 값) |
| 포트를 이미 사용 중 | 다른 프로젝트, 또는 끄지 못한 `java`·`node` 프로세스 | `netstat -ano`로 PID를 보고 내 프로세스인지 확인한 뒤 종료하거나 `SERVER_PORT`·`APP_PORT`를 바꿈 |
| 통합 테스트가 컨테이너를 찾지 못해 모두 실패 | Docker Desktop이 꺼져 있음 | Docker Desktop 실행 |

## 화면·로그인

| 증상 | 원인 | 해결 |
|---|---|---|
| 모든 API가 403 `Invalid CORS request` | 화면 주소가 `CORS_ALLOWED_ORIGINS`에 없음. 로컬은 5173·3000만 허용 | 허용 출처에 추가. Vite는 5173으로 고정돼 있음 |
| 요청은 성공했는데 "네트워크 오류" | 본문이 빈 202 응답을 JSON으로 읽어 예외 발생 | `client.ts`에서 빈 본문을 처리해 해결함. 새 호출은 `fetch`를 직접 쓰지 말고 `request()`를 쓴다 |
| 메일의 재설정 링크가 이메일 입력 화면으로 열림 | 렌더링 중에 주소의 토큰을 지워, 렌더링이 다시 시작되면 빈 주소를 읽음 | 읽기는 렌더링에서, 지우기는 `useEffect`에서 (`auth/useFragmentToken`) |
| 소셜 로그인 버튼이 보이지 않음 | 공급자 키가 없음 | `/api/users/social/providers`를 확인하고 키를 설정 |
| 8088(Compose `web`)에서 메일 링크가 5173으로 열림 | 링크 주소 기본값이 5173 | `PASSWORD_RESET_URL`·`EMAIL_VERIFICATION_URL` 지정 |
| 관리자 조회·통계·공통코드 메뉴가 없음 | 빌드할 때 켜는 설정 | `VITE_BACKOFFICE_ENABLED=true`로 다시 빌드 |

## 주문·결제

| 증상 | 원인 | 해결 |
|---|---|---|
| 상태 변경이 409 `INVALID_ORDER_STATUS` | 단계를 건너뛰었거나 다른 기기에서 먼저 처리함 | 주문을 다시 조회. 순서는 [주문 상태 전이도](order-status.md) |
| 결제가 503 `PAYMENT_UNAVAILABLE` | Redis에 연결하지 못해 결제를 시작하지 않음 | Redis를 확인하고 **같은 키**로 재시도 |
| 503 `PG_RESULT_UNKNOWN` | 토스 응답을 받지 못해 승인 여부를 모름 | 결제창을 새로 열지 말고 같은 요청을 재시도 |
| Slack에 `PgResultUnknown` | 토스 시간 초과·5xx가 승인 요청의 10%를 넘음 | 토스 장애 공지 확인. 결제를 직접 고치지 말 것 — 회복되면 복구 작업이 기록하거나 취소함. 45분 넘게 남으면 `PaymentAttemptStuck`이 울림 |
| Slack에 `PgAccessBlocked` | 토스 키가 틀리거나 바뀜(401), 호출 한도(429) | `TOSS_CLIENT_KEY`·`TOSS_SECRET_KEY` 확인. 청구는 되지 않음 |
| 주문·정산 변경이 5초쯤 뒤 503 | 다른 트랜잭션이 같은 행을 잠그고 있음 (`lock_timeout` 5초) | 재시도. 반복되면 `pg_stat_activity`에서 오래 열린 트랜잭션을 찾음 |
| 정산이 만들어지지 않음 | 배달 완료 전이거나, 다음 날 01:10 집계 전이거나, 그 시각에 서버가 꺼져 있었음 | 집계 시각이 지났는데 없으면 관리자 재집계 API (`POST /api/admin/settlements/reaggregate`) |

## 알림·이벤트

| 증상 | 원인 | 해결 |
|---|---|---|
| 결제했는데 알림이 없음 | 이벤트가 아직 `PENDING`이거나 재시도를 다 써 `FAILED` | `GET /api/admin/outbox-events?status=FAILED`로 확인하고 재발행 |
| 알림 처리에 실패한 메시지가 DLT에 쌓임 | 처리 중 예외 또는 형식 오류 | 원인을 고친 뒤 DLT 재처리 명령 ([로컬 확인 가이드](local-verification.md) 2-4) |
| DLT 재처리가 "이미 실행 중"으로 끝남 | 강제 종료된 실행이 남긴 락 (최대 30분) | 실행 중인 재처리가 없는지 확인하고 만료를 기다림 |
| 사장님 화면이 "30초마다 확인 중" | 실시간 연결이 연속 3번 실패함 | 서버와 프록시를 확인. 복구되면 자동으로 돌아옴 |

## 체험 배포

| 증상 | 원인 | 해결 |
|---|---|---|
| 첫 접속이 오래 걸림 | 무료 서버의 절전 | 정상. 화면이 깨우는 동안 안내 배너를 보여 줌 |
| 체험하기 버튼·데모 데이터가 없음 | `DEMO_DATA_ENABLED`가 꺼져 있음 (기본값) | `DEMO_*` 설정 후 재배포 ([운영 프로필](operations.md) 9-6) |
| 체험 관리자에게 일부 회원·매장이 보이지 않음 | 데모 데이터만 보이도록 제한함 | 정상 (`DemoAdminScope`, `DemoScope`) |
| 데모 데이터가 어질러짐 | 방문자가 함께 쓰는 계정 | 정산 관리 화면의 "데모 데이터 초기화" |

## 개발하면서 빠지기 쉬운 것

| 증상 | 원인 | 해결 |
|---|---|---|
| 적용된 마이그레이션을 고친 뒤 checksum 오류로 기동 실패 | Flyway가 적용된 파일의 변경을 거부함 | 파일을 되돌리고 다음 번호로 새 파일 작성 |
| `backoffice`에서 업무 예외가 났는데 저장됨 | `EgovBizException`은 체크 예외라 기본 설정으로는 롤백되지 않음 | `@Transactional(rollbackFor = Exception.class)` |
| `backoffice` 조회가 `permission denied` | 전용 계정에 권한이 없는 테이블·컬럼 | `backoffice/db/grants.sql`에 필요한 만큼 추가 |
| 통계 값이 다른 컬럼 값으로 채워짐 | MyBatis가 이름으로 매핑하는데 계산 컬럼에 별칭이 없음 | 계산한 컬럼에 항상 별칭 |
| 통합 테스트 정리에서 외래 키 오류 | 자식 테이블보다 부모를 먼저 지움 | FK 역순으로 삭제 ([ERD](erd.md)) |
| `npm test`가 `document is not defined`로 실패 | 화면 테스트 파일에 환경 지정이 없음 | 첫 줄에 `// @vitest-environment jsdom` |
