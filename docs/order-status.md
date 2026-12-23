# 주문 상태 전이도

주문이 어떤 순서로 바뀌고, 그때 결제·알림·정산에 무슨 일이 생기는지 한 장으로 본다.
요청·응답 형식은 [API 명세](api.md), 정산 계산은 [정산 기준](settlement-policy.md)에 있다.

## 1. 주문 상태

```mermaid
stateDiagram-v2
    [*] --> ORDER_REQUEST: 고객 주문
    ORDER_REQUEST --> PAYMENT_COMPLETED: 고객 결제
    PAYMENT_COMPLETED --> ORDER_ACCEPTED: 사장님 수락
    ORDER_ACCEPTED --> COOKING: 사장님 조리 시작
    COOKING --> DELIVERING: 사장님 배달 출발
    DELIVERING --> DELIVERY_COMPLETED: 사장님 배달 완료
    ORDER_REQUEST --> ORDER_CANCELLED: 고객 취소
    PAYMENT_COMPLETED --> ORDER_CANCELLED: 고객 취소 / 사장님 거절
    DELIVERY_COMPLETED --> [*]
    ORDER_CANCELLED --> [*]
```

| 상태 | 고객 화면 | 사장님 화면 |
|---|---|---|
| `ORDER_REQUEST` | 결제 대기 | 결제 대기 (처리할 것 없음) |
| `PAYMENT_COMPLETED` | 결제 완료 | 수락 대기 |
| `ORDER_ACCEPTED` | 주문 수락 | 조리 대기 |
| `COOKING` | 조리 중 | 조리 중 |
| `DELIVERING` | 배달 중 | 배달 중 |
| `DELIVERY_COMPLETED` | 배달 완료 | 배달 완료 |
| `ORDER_CANCELLED` | 취소 / 매장 거절 | 취소 / 거절 |

- 그림에 없는 전이는 모두 409다. 건너뛰기와 되돌리기도 없다
- 규칙은 `entity.Order`의 메서드에만 있다. 상태를 임의 값으로 바꾸는 메서드는 없다
- 거절은 상태를 따로 두지 않고 `ORDER_CANCELLED` + `orders.reject_*`로 구분한다. 취소된 주문을 거르는 정산·통계가 그대로 맞기 때문이다

## 2. 전이마다 함께 일어나는 일

모두 주문 행을 잠근(`FOR UPDATE`) 한 트랜잭션에서 처리한다. 하나라도 실패하면 함께 롤백된다.

| 전이 | 누가 · API | 결제 | 이벤트 → 알림 |
|---|---|---|---|
| → `PAYMENT_COMPLETED` | 고객 · `POST /api/payments`, 토스 승인 | 생성 (`COMPLETED`) | `PAYMENT_COMPLETED` → 고객·사장님 + 사장님 실시간 알림 |
| → `ORDER_ACCEPTED` | 사장님 · `PATCH /api/orders/{id}/status` | - | 없음 |
| → `COOKING` | 〃 | - | 없음 |
| → `DELIVERING` | 〃 | - | 없음 |
| → `DELIVERY_COMPLETED` | 〃 | - (`delivered_at` 기록 = 정산 기준 시각) | `DELIVERY_COMPLETED` → 고객 |
| → `ORDER_CANCELLED` (고객 취소) | 고객 · `PATCH /api/orders/{id}/cancel` | 있으면 `CANCELLED` | 결제한 주문이면 `ORDER_CANCELLED` → 사장님 + 사장님 실시간 알림. 결제 전이면 없음 |
| → `ORDER_CANCELLED` (거절) | 사장님 · `PATCH /api/orders/{id}/reject` | `CANCELLED` | `ORDER_REJECTED` → 고객 |

- 알림이 없는 전이는 고객 화면이 10초마다 다시 조회해 반영한다 (`orders/orderLive`)
- 토스를 거친 결제의 취소는 커밋한 뒤 토스에 요청하고, 실패하면 재시도한다 ([구조](architecture.md) 토스페이먼츠 장)

## 3. 결제 상태

```mermaid
stateDiagram-v2
    [*] --> COMPLETED: 결제
    COMPLETED --> CANCELLED: 주문 취소·거절 (수락 전)
    COMPLETED --> PARTIALLY_REFUNDED: 관리자 부분 환불 (배달 완료 후)
    COMPLETED --> REFUNDED: 관리자 전액 환불 (배달 완료 후)
    PARTIALLY_REFUNDED --> PARTIALLY_REFUNDED: 추가 부분 환불
    PARTIALLY_REFUNDED --> REFUNDED: 남은 금액 환불
    CANCELLED --> [*]
    REFUNDED --> [*]
```

환불은 결제만 바꾸고 주문은 `DELIVERY_COMPLETED`로 남는다. 따라서 두 상태의 가능한 조합은 다음뿐이다.

| 주문 | 결제 |
|---|---|
| `ORDER_REQUEST` | 없음 |
| `PAYMENT_COMPLETED` · `ORDER_ACCEPTED` · `COOKING` · `DELIVERING` | `COMPLETED` |
| `DELIVERY_COMPLETED` | `COMPLETED` · `PARTIALLY_REFUNDED` · `REFUNDED` |
| `ORDER_CANCELLED` | 없음(결제 전 취소) 또는 `CANCELLED` |

수락한 뒤 배달이 끝나기 전에는 취소도 환불도 할 수 없다.

## 4. 정산과 만나는 지점

- 배달이 끝난 주문만, `delivered_at` 날짜의 정산에 들어간다
- 취소는 배달 전에만 되므로 정산에 영향이 없다
- 환불은 이미 만든 정산을 고치지 않고 이후 정산에서 뺀다
- 정산 자체의 상태는 `PENDING → CONFIRMED → PAID` 한 방향이다

## 5. 동시에 요청하면

먼저 잠금을 얻은 요청이 이기고, 나중 요청은 바뀐 상태를 읽어 409를 받는다.

| 겹치는 요청 | 나중 요청의 응답 |
|---|---|
| 고객 취소 ↔ 사장님 수락 | 취소가 늦으면 `ORDER_NOT_CANCELLABLE`, 수락이 늦으면 `INVALID_ORDER_STATUS` |
| 고객 취소 ↔ 사장님 거절 | `ORDER_ALREADY_CANCELLED` |
| 사장님 두 기기에서 같은 단계 처리 | `INVALID_ORDER_STATUS` |

화면은 이 409를 받으면 주문을 다시 불러온다 (`api/errorMessages`의 `isStaleOrderState`).

## 6. 상태를 추가할 때 고칠 곳

- 서버: `OrderStatus`, `Order`의 전이 메서드, `OrderService.statusOrder`, 필요하면 `DemoDataSeeder`
- 화면: `api/types.ts`, `orders/orderFlow.ts`(다음 단계), `components/format.tsx`(문구·색), `admin/statistics.ts`(표시 순서), `OwnerOrdersPage`(필터·색)
- 알림을 보내려면 `OutboxEventType`과 `outbox_events`의 CHECK 제약(새 마이그레이션)도 바꾼다
- `orders.status`에는 값 목록 CHECK가 없어 상태만 추가할 때는 마이그레이션이 필요 없다
- 새 상태가 저장된 뒤에는 이전 버전 서버가 그 주문을 읽지 못한다. 되돌릴 때 주의한다
