# TODO — eGovFrame 운영 관리 모듈 고도화

기존 앱(Boot 4.1 + JPA)은 유지하고, 아직 없는 운영 관리 기능을 `backoffice/`(eGovFrame + MyBatis)로 추가한다.
결정 이유와 대안은 [docs/egovframe-adoption.md](docs/egovframe-adoption.md), 이전 작업 기록은 [docs/WORKLOG.md](docs/WORKLOG.md).

- 단계마다 이슈·브랜치·PR 하나로 나누고, 끝나면 승인을 받은 뒤 다음 단계로 간다
- commit·push·merge는 사용자가 직접 한다
- AWS 등 비용이 드는 리소스는 승인 없이 만들지 않는다

## P0 — 도입 검증

- [x] 저장소 분석, eGovFrame 호환성 조사, 방안 결정 (방안 C, 2026-12-23 승인)
- [x] 호환성 검증 (`backoffice/`, 2026-12-23) — 테스트 13건 통과
  - [x] eGovFrame 5.0.2 의존성을 공식 Maven 저장소에서 받기
  - [x] eGovFrame + MyBatis 컴파일·기동
  - [x] PostgreSQL 18에서 Mapper XML 조회 1건
  - [x] 기존 앱이 발급한 JWT 검증

## P1 — 핵심 기능

- [x] 공통코드 관리 (V26 마이그레이션, API, 관리자 화면, 2026-12-23)
- [x] 주문·매출 통계 대시보드 (2026-12-23, 마이그레이션 없음)
- [x] 회원·가게·주문 통합 검색, 처리 이력 조회 (2026-12-23, 마이그레이션 없음)
- [x] 환불 처리자·매장 수수료율 변경 이력 저장 (기존 앱, V29, 2026-12-23)
- [x] 사장님 주문 거절 + 자동 환불 (기존 앱, V27, 2026-12-23)
- [x] 주문 생성 중복 방지 (기존 앱, V28, 2026-12-23)

운영 관리 모듈 공통 조건
- 체험 관리자도 DB 역할은 ADMIN이라 지금 인증을 그대로 통과한다. 공개된 체험 관리자가 실제 회원 정보를 보지 못하도록, 첫 API부터 데모 데이터로 범위를 제한한다
  - 쓰기는 P1-1에서 막았다(GET 외 전부 403). 회원·주문을 **조회**하는 API는 만들 때 `DemoScope.visibleOwner`(매장)와 `visibleUsernames`(회원 아이디)를 SQL 조건으로 넘긴다 (통계·검색·이력에 적용됨)
- 주문·결제·정산은 읽기만 한다 (DB 계정 권한으로도 제한 — `backoffice/db/grants.sql`에 필요한 컬럼만 추가)
- Flyway는 기존 앱만 실행한다

## P2 — 기능 보완·CI

- [x] 가게 정보 수정 — 이름·소개, 사장님 본인 매장만 (기존 앱, V30)
- [x] 조리 상태 — 수락 → 조리 중 → 배달 중 → 배달 완료, 마이그레이션 없음 (기존 앱)
- [x] 고객 주문 취소 시 사장님 알림 — 결제한 주문만, 실시간 화면 반영 (기존 앱, V31)
- [x] CI에 `backoffice` 빌드·테스트 추가 (`backoffice.yml`, 2026-12-23) — GitHub에서 첫 실행 확인은 푸시 후
- [x] `backoffice/Dockerfile`, CI에 Docker 이미지 빌드 추가 (`ci.yml`·`backoffice.yml`의 `image`, 2026-12-23) — GitHub에서 첫 실행 확인은 푸시 후
- [x] Docker Compose에 `backoffice` + Nginx 추가 (`web` 프로필, 2026-12-23)
- [x] React Testing Library 도입 — 사장님 주문 관리·주문 상세·내 매장 화면 테스트 20건 (2026-12-23)
- [x] 문서: 주문 상태 전이도(`docs/order-status.md`), 트러블슈팅(`docs/troubleshooting.md`), 코드 리뷰 체크리스트(`docs/review-checklist.md`)

## P3 — 배포

- [ ] AWS EC2 배포 + 헬스 체크 (비용 승인 후)

## 하지 않기로 한 것

- 기존 앱을 Boot 3.5로 낮추기, 기존 JPA 리포지토리를 MyBatis로 바꾸기
- 배달 기사 배정 — 새 역할과 화면이 필요해 효과에 비해 범위가 큼
- 기존 API 응답을 공통 형식으로 감싸기 — 프론트 계약이 깨짐
