-- 공통코드 (운영 관리 모듈 backoffice P1-1) — 배포 없이 바꿀 수 있어야 하는 선택지 목록
--   이 앱(JPA)에는 엔티티가 없음: 읽고 쓰는 쪽은 backoffice(MyBatis), 스키마 변경만 여기서 실행
--
-- 주문·결제·정산 상태처럼 코드의 enum과 상태 전이 규칙에 묶인 값은 넣지 않음
--   → 여기서 바꿔도 동작은 바뀌지 않아 화면과 실제 규칙이 어긋남
--
-- 삭제하지 않고 enabled = false로만 숨김, 코드 값(group_code, code)은 만든 뒤 바꾸지 않음
--   → 이미 그 코드를 저장한 과거 기록의 뜻이 사라지거나 달라지지 않도록
-- version    : 두 관리자가 같은 행을 동시에 고칠 때 늦게 저장한 쪽을 409로 막는 값 (수정할 때마다 +1)
-- updated_by : 마지막으로 바꾼 관리자 아이디. FK가 아닌 이유 — 회원이 지워져도 누가 바꿨는지는 남아야 함. NULL = 마이그레이션

CREATE TABLE common_code_groups (
    group_code  varchar(50)  NOT NULL,
    name        varchar(100) NOT NULL,
    description varchar(255),
    version     integer      NOT NULL DEFAULT 0,
    created_at  timestamp(6) NOT NULL,
    updated_at  timestamp(6) NOT NULL,
    updated_by  varchar(20),
    CONSTRAINT common_code_groups_pkey PRIMARY KEY (group_code),
    CONSTRAINT common_code_groups_group_code_check CHECK (group_code ~ '^[A-Z][A-Z0-9_]*$')
);

-- 조회는 항상 그룹 단위라 PK (group_code, code)의 앞부분으로 충분 → 인덱스를 따로 두지 않음 (그룹당 많아야 수십 행)
CREATE TABLE common_codes (
    group_code  varchar(50)  NOT NULL,
    code        varchar(50)  NOT NULL,
    name        varchar(100) NOT NULL,
    sort_order  integer      NOT NULL,
    enabled     boolean      NOT NULL DEFAULT true,
    version     integer      NOT NULL DEFAULT 0,
    created_at  timestamp(6) NOT NULL,
    updated_at  timestamp(6) NOT NULL,
    updated_by  varchar(20),
    CONSTRAINT common_codes_pkey PRIMARY KEY (group_code, code),
    CONSTRAINT fk_common_codes_group FOREIGN KEY (group_code) REFERENCES common_code_groups (group_code),
    CONSTRAINT common_codes_code_check CHECK (code ~ '^[A-Z][A-Z0-9_]*$'),
    CONSTRAINT common_codes_sort_order_check CHECK (sort_order >= 0)
);

-- 첫 그룹: 사장님 주문 거절 사유 — 거절 기능(TODO.md P1)이 쓸 목록. 아직 이 값을 읽는 기능은 없음
INSERT INTO common_code_groups (group_code, name, description, created_at, updated_at)
VALUES ('ORDER_REJECT_REASON', '주문 거절 사유', '사장님이 주문을 거절할 때 고르는 사유', LOCALTIMESTAMP, LOCALTIMESTAMP);

INSERT INTO common_codes (group_code, code, name, sort_order, created_at, updated_at)
VALUES ('ORDER_REJECT_REASON', 'SOLD_OUT', '재료 소진', 10, LOCALTIMESTAMP, LOCALTIMESTAMP),
       ('ORDER_REJECT_REASON', 'STORE_BUSY', '주문이 많아 조리 불가', 20, LOCALTIMESTAMP, LOCALTIMESTAMP),
       ('ORDER_REJECT_REASON', 'CLOSING_SOON', '영업 종료', 30, LOCALTIMESTAMP, LOCALTIMESTAMP),
       ('ORDER_REJECT_REASON', 'OUT_OF_DELIVERY_AREA', '배달 불가 지역', 40, LOCALTIMESTAMP, LOCALTIMESTAMP),
       ('ORDER_REJECT_REASON', 'ETC', '기타', 90, LOCALTIMESTAMP, LOCALTIMESTAMP);
