# 전자정부프레임워크 도입 결정 기록

상태: 방안 C 채택(2026-12-23), 호환성 검증, 공통코드(P1-1), 주문·매출 통계(P1-2), 통합 검색·처리 이력(P1-3) 완료. 작업 목록은 [TODO.md](../TODO.md).

## 배경

기존 앱은 Spring Boot 4.1.1(Spring Framework 7)이고, eGovFrame 실행환경은 Boot 3.5(Spring Framework 6.2) 기준이다.
2026-12-23 기준으로 Boot 4 지원 근거는 찾지 못했다.

| eGovFrame | Spring Boot | Spring Framework | 비고 |
|---|---|---|---|
| 5.0.2 Final | 3.5.6 | 6.2.11 | 부모 POM에서 확인. **채택** |
| 5.1.0 Beta 2 | 3.5.16 | 6.2.19-egov.2 | 보안 패치 백포트, 아직 베타 |

## 대안

| 방안 | 판단 |
|---|---|
| A. 기존 앱을 Boot 3.5로 낮춤 | 무료 지원이 끝난(2026-06-30) 버전으로 후퇴하고 회귀 위험이 큼 → 제외 |
| B. Boot 4.1에 eGovFrame JAR 추가 | 공식 지원 근거가 없는 강제 결합 → 제외 |
| **C. 별도 모듈 `backoffice/`** | 공식 조합을 그대로 쓰고 기존 앱을 건드리지 않음 → **채택** |
| D. 기존 앱에 MyBatis만 추가 | eGovFrame을 쓰지 않음 → 제외 |

감수하는 점: 앱이 둘이라 배포·인증·스키마 버전을 함께 관리해야 한다.

## 역할 경계

- 기존 앱: 주문·결제·정산 처리(JPA), 스키마 변경(Flyway)
- `backoffice`: 공통코드, 통계, 이력, 통합 검색(MyBatis). 조건이 많은 조회·집계라 SQL을 직접 관리하는 이점이 있다
- 빌드도 분리한다. eGovFrame은 부모 POM으로 버전을 맞추는 Maven 방식이 기본이라 `backoffice`는 Maven, 기존 앱은 Gradle

## 적용한 eGovFrame 기능

| 기능 | 쓰는 이유 |
|---|---|
| `EgovAbstractServiceImpl` | `processException`으로 메시지 키 기반 업무 예외(`EgovBizException`)를 만든다 |
| `LeaveaTrace` | 위 클래스가 이름으로 주입받는 필수 빈. 추적 처리기는 아직 등록하지 않음 |
| `@EgovMapper` + `MapperConfigurer` | Mapper 인터페이스를 찾아 `sqlSession`에 연결한다 |

공통컴포넌트는 넣지 않았다. 회원·권한 구조가 기존 앱과 겹친다.

## P0 검증 결과 (2026-12-23)

`backoffice` 테스트 13건 통과(호환성 5, 토큰 인증 7, DB 장애 1), 실행 JAR 생성 확인. 기존 앱의 마이그레이션 V1~V25를 PostgreSQL 18 컨테이너에 그대로 적용하고 실행했다.

- Boot 3.5.6 / Spring 6.2.11로 기동, 헬스 체크 200
- `@EgovMapper` + XML 조회, 동적 SQL(`orders` 테이블) 실행. 주문 데이터는 넣지 않아 집계 값 자체는 확인하지 않음
- 업무 예외와 한글 메시지
- 읽기 전용 커넥션에서 쓰기 거절 (P1-1부터 DB 계정 권한으로 대체)
- 기존 앱의 `JwtProvider`를 실제로 실행해 만든 토큰(테스트 키)으로 인증

P1-1에서 두 앱을 같은 DB(임시 컨테이너)에 띄우고, 기존 앱에서 로그인한 토큰으로 `backoffice` API와 화면까지 이어지는 것을 브라우저로 확인했다.

## 인증

토큰 발급·재발급은 기존 앱만 하고, `backoffice`는 같은 `JWT_SECRET`으로 검증만 한다.

| 상황 | 응답 |
|---|---|
| 토큰 없음 | 401, `code` 없음 |
| 만료 | 401 `TOKEN_EXPIRED` → 프론트가 재발급 |
| 위조·서명 없음·삭제된 회원 | 401 `TOKEN_INVALID` → 재로그인 |
| DB 역할이 ADMIN이 아님 | 403 |
| 역할을 조회할 수 없음(DB 장애) | 503 |

- 역할은 토큰의 `role`이 아니라 DB 값으로 판단한다. 권한을 회수하면 토큰 만료(최대 15분)를 기다리지 않고 바로 막힌다. 대가는 요청마다 조회 1번
- 헬스 체크를 뺀 모든 경로가 ADMIN 전용이라, 새 API에 규칙을 빠뜨려도 열리지 않는다
- 체험 관리자(`demo-data.admin-username`, 기본 `demoadmin`)는 조회(GET)만 된다. 나머지는 403 `DEMO_ADMIN_SCOPE`. 누구나 비밀번호 없이 들어오는 계정이라, 데모가 꺼진 환경에서도 이 아이디의 쓰기는 막는다
- 오류 본문은 기존 앱과 같은 필드를 쓴다. `traceId`는 추적 필터가 생기기 전까지 null
- 대안: 비대칭 키(RS256)면 검증하는 쪽에 발급 능력이 없어 더 안전하지만 기존 앱의 발급 방식까지 바꿔야 해 보류

## 공통코드 (P1-1, V26)

배포 없이 바꿀 수 있어야 하는 선택지 목록이다. 첫 그룹은 주문 거절 사유(`ORDER_REJECT_REASON`)이고, 기존 앱의 사장님 주문 거절(V27)이 사용 중인 사유만 읽는다. 여기서 사유를 숨기면 사장님 화면의 선택지에서 바로 빠지고, 모두 숨기면 주문을 거절할 수 없다.

- 주문·결제·정산 상태는 넣지 않는다. enum과 상태 전이 규칙에 묶여 있어 여기서 바꿔도 동작은 그대로다
- 삭제하지 않고 "사용 안 함"으로 숨기며, 코드 값은 만든 뒤 바꾸지 않는다. 과거 기록이 코드를 참조하기 때문이다
- 동시 수정은 `version`으로 막는다. 늦게 저장한 쪽은 409
- 마지막으로 바꾼 관리자는 `updated_by`에 남기고, 응답에는 넣지 않는다(체험 관리자에게 실제 관리자 아이디가 보이지 않도록)

| 메서드 | 경로 (`/api/backoffice/code-groups` 아래) | 설명 |
|---|---|---|
| GET | `/` | 그룹 목록 (코드 수 포함) |
| POST | `/` | 그룹 추가 `{groupCode, name, description}` → 201 |
| PUT | `/{groupCode}` | 그룹 수정 `{name, description, version}` (화면은 아직 없음) |
| GET | `/{groupCode}/codes` | 코드 목록 — 사용 안 함 포함, 정렬 순서대로 |
| POST | `/{groupCode}/codes` | 코드 추가 `{code, name, sortOrder}` → 201 |
| PUT | `/{groupCode}/codes/{code}` | 코드 수정 `{name, sortOrder, enabled, version}` |

오류: 입력 400, 없음 404, 코드 중복·동시 수정 409, 체험 관리자의 쓰기 403.

화면은 `/admin/codes`이고 `VITE_BACKOFFICE_ENABLED=true`로 빌드했을 때만 메뉴에 보인다. 지금 배포(Vercel)에는 `backoffice`가 없어 숨겨져 있다.

## 주문·매출 통계 (P1-2)

`GET /api/backoffice/statistics/sales?from=2026-12-01&to=2026-12-23` — 양 끝 날짜 포함, 최대 90일. 화면은 `/admin/statistics`(최근 7·30·90일).

| 항목 | 기준 |
|---|---|
| 매출·결제 건수 (`summary`, `daily`, `topStores`) | 결제일(`paid_at`). 취소된 결제는 제외하므로, 나중에 취소되면 그 결제일의 매출이 줄어든다 |
| 환불 | 환불일(`payment_refunds.refunded_at`). 지난 날짜의 매출을 바꾸지 않는다. 기간 전 결제의 환불도 들어가 순매출이 음수일 수 있다 |
| 수수료 | 매출의 수수료 − 환불로 취소된 수수료 |
| 주문 상태 (`orderStatuses`) | 주문일(`created_at`). 결제하지 않은 주문도 포함하고, 상태는 조회 시점 값이다 |
| 매장 순위 (`topStores`) | 매출 상위 10곳. 환불은 빼지 않는다 |

- 정산은 배달완료일 기준이라 같은 날짜라도 금액이 다르다. 화면에도 적어 두었다
- 조회 3개를 한 트랜잭션(`REPEATABLE_READ`)으로 묶어, 조회 사이에 결제가 들어와도 합계와 매장별 금액이 어긋나지 않는다
- 체험 관리자는 데모 사장님(`demo-data.owner-username`)의 매장만 집계한다(`DemoScope`). 데모 사장님이 없으면 전체가 아니라 빈 결과다

인덱스는 추가하지 않았다. PostgreSQL 18 컨테이너에 1년 치 주문·결제 각 100만 건을 넣고 비교했다(2026-12-23, 개발 PC, 단순화한 SQL로 2번씩 실행).

| 조회 | 인덱스 없음 | `paid_at`·`created_at` 인덱스 |
|---|---|---|
| 일별 매출 30일 | 98~106ms | 63~64ms |
| 일별 매출 90일 | 233~288ms | 188~199ms |
| 상태별 주문 30일 | 17~18ms | 17~20ms |
| 상태별 주문 90일 | 55~62ms | 29~32ms |

관리자가 가끔 여는 화면이라 이 차이보다 주문·결제 쓰기마다 드는 비용이 더 크다고 판단했다. 대신 집계가 길어져도 기존 앱에 영향을 주지 않도록 `backoffice` 연결에 `statement_timeout` 10초를 걸었다.

## 통합 검색·처리 이력 (P1-3)

| 기능 | 메서드 | 주소 |
|---|---|---|
| 통합 검색 | GET | `/api/backoffice/search?q=` |
| 처리 이력 (최신순 20건씩) | GET | `/api/backoffice/histories?type=&page=` |

통합 검색
- 회원은 아이디 일부, 매장은 이름이나 사장님 아이디 일부로 찾는다. 주문은 주문번호(`12`, `#12`)·회원 아이디·매장 이름이 **정확히 같을 때**만 최신순으로 찾는다. 종류마다 10건까지이고 더 있으면 `hasMore`가 true다
- 검색어는 2~50자(주문번호는 한 자리도 가능), 아니면 400. `%`·`_`는 글자 그대로 찾는다
- 이메일·배송 주소·요청사항은 응답에 없고, DB 계정에 읽을 권한도 없다

처리 이력
- 새 테이블을 만들지 않고 기존 기록을 합쳐 보여 준다: `settlement_status_histories`(관리자가 한 재집계·확정·지급), `owner_applications`(승인·거절), `payment_refunds`(환불), `store_fee_rate_histories`(매장 수수료율 변경, V29부터)
- `type`은 `SETTLEMENT`·`OWNER_APPLICATION`·`REFUND`·`FEE_RATE`, 생략하면 전체. `page`는 0~1000
- 볼 수 없는 것: V29 이전에 환불한 관리자(`actor`가 null)와 수수료율 변경, Outbox 재발행(기록 없음), 공통코드 수정(마지막 수정자만 남아 제외). 스케줄러의 매일 집계는 사람이 한 처리가 아니라 뺐다

체험 관리자 범위
- 매장·주문·이력은 데모 매장만, 회원과 전환 신청은 데모 회원 4명만
- 데모 매장에 주문한 다른 회원이나 데모 정산을 처리한 실제 관리자의 아이디는 null로 가린다. 다른 회원의 아이디로 검색해도 결과가 없다

성능 (임시 DB, 회원 10만·매장 1천·주문 50만·정산 이력 20만 건, 각 1회 측정, 조회 형태를 단순화한 SQL)
- 회원 부분 일치 54ms, 매장 2ms, 주문(회원·매장 기준) 1ms 미만, 정산 이력 첫 페이지 101ms·2만 건 뒤 117ms → 인덱스를 추가하지 않았다

## DB 계정 권한

`backoffice`는 전용 계정 `delivery_backoffice`로 접속한다. 권한은 `backoffice/db/grants.sql`에 필요한 만큼만 적는다.

- 쓰기는 공통코드 테이블의 INSERT와 일부 컬럼 UPDATE뿐이다. 주문·결제·정산 쓰기와 비밀번호 해시 조회는 DB가 거절한다
- 통합 테스트도 이 계정으로 실행한다. 권한을 빠뜨리면 테스트가 실패한다
- 기존 앱의 계정(스키마 소유자)으로 접속해도 동작은 하지만 이 보호가 사라진다
- 기동할 때 V29까지 적용됐는지 확인하고, 아니면 기동에 실패한다

## 발견한 문제

| 문제 | 해결 |
|---|---|
| Hikari `read-only: true`만으로는 트랜잭션 밖의 `DELETE`가 실행됨 | P0에서는 드라이버 `readOnlyMode: always`로 막았고, 쓰기 기능이 생긴 P1-1부터는 DB 계정 권한으로 대체 |
| MyBatis가 record를 컬럼 이름으로 채워, 별칭 없는 `COALESCE(...)`가 여러 개면 첫 값이 반복해서 들어감 (매출 자리에 건수) | 계산한 컬럼에는 항상 별칭을 붙임 |
| `EgovBizException`은 체크 예외라 `@Transactional` 기본 설정에서는 예외가 나도 커밋됨 | 쓰기 서비스에 `rollbackFor = Exception.class` |
| Flyway가 클래스패스에 있으면 이 모듈에서도 자동 실행됨 | `spring.flyway.enabled: false` |
| eGovFrame은 Log4j2, Boot 기본은 Logback | Logback 스타터 제외, Log4j2 스타터 사용 |

## 남은 위험

- Boot 3.5·Spring 6.2의 무료 지원이 끝났고 5.0.2는 그중에서도 초기 버전(3.5.6)을 쓴다. 외부 공개 전에 5.1 Final 출시 여부를 확인하고 올린다
- Boot 3.5.6의 Flyway(11.7.2)는 PostgreSQL 17까지만 검증됐다는 경고를 남긴다. 테스트에서만 쓰고, 운영 마이그레이션은 기존 앱이 실행하므로 영향은 테스트에 한정된다
- 체험 관리자의 쓰기는 막았지만 조회는 통과한다. 회원·주문을 조회하는 API를 추가할 때마다 `DemoScope`로 범위를 제한해야 한다(통계·검색·이력은 적용). 공통코드는 개인정보가 없어 그대로 보여 준다
- `JWT_SECRET`을 공유하므로 `backoffice`에서 키가 유출되면 기존 앱의 토큰도 위조할 수 있다

## 실행

```bash
cd backoffice
./mvnw package   # Docker 실행 필요
```

실행할 때는 `DB_URL`, `DB_USERNAME`, `DB_PASSWORD`, `JWT_SECRET`(기존 앱과 같은 값)이 필요하고 기본 포트는 8092(`BACKOFFICE_PORT`)이다.

처음 한 번, 기존 앱을 띄워 V29까지 적용한 뒤 DB 계정을 만든다. 스키마 소유자로 `psql`에 접속해 실행한다.

```sql
CREATE ROLE delivery_backoffice LOGIN;
\password delivery_backoffice
\i backoffice/db/grants.sql
```

Docker Compose로 화면까지 함께 띄우면 위 계정 준비가 자동이다. 루트 `.env`에 `BACKOFFICE_DB_PASSWORD`를 넣고 실행한 뒤 http://localhost:8088 을 연다.

```bash
docker compose --profile web up --build -d
```

- 시작 순서: 기존 앱(마이그레이션 완료) → `backoffice-db`(계정·`grants.sql`, 매번 다시 실행) → `backoffice` → `web`(Nginx)
- Nginx가 `/api/backoffice`는 `backoffice`로, 나머지 `/api`는 기존 앱으로 넘긴다. `backoffice`의 포트는 호스트에 열지 않는다
- 실행 중 `backoffice`가 내려가면 그 API만 502가 되고 주문·결제 화면은 계속 동작한다
- 소셜 로그인과 메일 링크는 기본으로 5173 화면을 가리킨다. 8088에서 소셜 로그인을 쓰려면 `.env`의 `SOCIAL_FRONTEND_CALLBACK_URL`을 `http://localhost:8088/oauth/callback`으로 바꾸고, 공급자 콘솔에 `http://localhost:8088/login/oauth2/code/{공급자}`를 등록한다(확인하지 않음)

이미지만 따로 실행할 때도 같은 환경변수를 넘긴다. 접속 정보와 비밀 값은 이미지에 없고, 빠지면 기동에 실패한다.

```bash
docker build -t delivery-backoffice backoffice
docker run -p 127.0.0.1:8092:8092 -e DB_URL -e DB_USERNAME -e DB_PASSWORD -e JWT_SECRET delivery-backoffice
```

`DB_URL`의 호스트는 컨테이너에서 접속할 수 있는 주소여야 한다(`localhost`는 컨테이너 자신을 가리킨다).

`grants.sql`이 바뀌면 마지막 줄만 다시 실행한다. 화면까지 보려면 `frontend/.env`에 `VITE_BACKOFFICE_ENABLED=true`를 넣고 `npm run dev`를 실행한다. 개발 서버가 `/api/backoffice`를 8092로 전달한다.

## 참고

- [eGovFrame 실행환경 릴리즈](https://github.com/eGovFramework/egovframe-runtime/releases)
- [eGovFrame 5.0 시작 문서](https://egovframe.go.kr/docs/5.0/getting-started/)
- [Spring Boot 지원 기간](https://endoflife.date/spring-boot)
