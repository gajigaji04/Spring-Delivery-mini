package com.sparta.springdeliverymini.repository;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

// 대사용 내부 기록 조회 (V33) — 결제·취소 요청·승인 시도를 결제 키 하나로 모아 봄
// 엔티티가 아니라 SQL인 이유: 세 테이블이 FK 없이 결제 키로만 이어지는 행(결제가 없는 보상 취소·시도)까지 함께 봐야 함
@Repository
@RequiredArgsConstructor
public class ReconciliationQueryRepository {

    private static final int CHUNK = 1000; // IN 목록이 커져 PostgreSQL 파라미터 한도를 넘지 않도록 나눔

    private final NamedParameterJdbcTemplate jdbc;

    // 결제 키 하나의 내부 상태
    //   amount·remaining : 결제 금액 · 취소·환불 뒤 남아야 할 금액 (결제가 없으면 null)
    //   canceledInDay    : 대사 날짜에 끝난 토스 취소 금액 / canceledTotal: 지금까지 끝난 토스 취소 금액
    //   inProgress       : 승인 복구 또는 토스 취소가 아직 진행 중
    //   cancelFailed     : 토스 취소가 최종 실패
    public record InternalState(Long orderId, Long amount, Long remaining, LocalDateTime approvedAt,
                                long canceledInDay, long canceledTotal, boolean inProgress, boolean cancelFailed) {

        public boolean hasPayment() {
            return amount != null;
        }
    }

    // 그 날짜에 내부에서 움직인 결제 키 — 토스 목록에 없는 결제(INTERNAL_ONLY)를 찾으려면 내부 쪽에서도 출발해야 함
    public List<String> findKeysMovedBetween(LocalDateTime from, LocalDateTime to) {
        return jdbc.queryForList("""
                SELECT pg_payment_key FROM payments WHERE pg_approved_at >= :from AND pg_approved_at < :to
                UNION
                SELECT payment_key FROM pg_cancel_requests
                WHERE (requested_at >= :from AND requested_at < :to) OR (completed_at >= :from AND completed_at < :to)
                """, new MapSqlParameterSource().addValue("from", from).addValue("to", to), String.class);
    }

    // 기록이 하나도 없는 키는 결과에 없음
    public Map<String, InternalState> findStates(Collection<String> keys, LocalDateTime from, LocalDateTime to) {
        Map<String, InternalState> result = new HashMap<>();
        List<String> all = new ArrayList<>(keys);
        for (int i = 0; i < all.size(); i += CHUNK) {
            MapSqlParameterSource params = new MapSqlParameterSource()
                    .addValue("keys", all.subList(i, Math.min(i + CHUNK, all.size())))
                    .addValue("from", from).addValue("to", to);
            jdbc.query("""
                    WITH cancels AS (
                        SELECT payment_key,
                               coalesce(sum(amount) FILTER (WHERE status = 'DONE'), 0) AS total,
                               coalesce(sum(amount) FILTER (WHERE status = 'DONE' AND completed_at >= :from
                                                              AND completed_at < :to), 0) AS in_day,
                               bool_or(status = 'PENDING') AS pending,
                               bool_or(status = 'FAILED') AS failed
                        FROM pg_cancel_requests WHERE payment_key IN (:keys) GROUP BY payment_key),
                    keys AS (
                        SELECT pg_payment_key AS payment_key FROM payments WHERE pg_payment_key IN (:keys)
                        UNION SELECT payment_key FROM payment_attempts WHERE payment_key IN (:keys)
                        UNION SELECT payment_key FROM cancels)
                    SELECT k.payment_key, coalesce(p.order_id, a.order_id) AS order_id, p.amount,
                           CASE WHEN p.status = 'CANCELLED' THEN 0 ELSE p.amount - p.refunded_amount END AS remaining,
                           p.pg_approved_at, coalesce(c.in_day, 0) AS in_day, coalesce(c.total, 0) AS total,
                           coalesce(c.pending, false) OR coalesce(a.status IN ('REQUESTED', 'UNKNOWN'), false) AS in_progress,
                           coalesce(c.failed, false) AS cancel_failed
                    FROM keys k
                    LEFT JOIN payments p ON p.pg_payment_key = k.payment_key
                    LEFT JOIN payment_attempts a ON a.payment_key = k.payment_key
                    LEFT JOIN cancels c ON c.payment_key = k.payment_key
                    """, params, rs -> {
                result.put(rs.getString("payment_key"), new InternalState(
                        rs.getObject("order_id", Long.class), rs.getObject("amount", Long.class),
                        rs.getObject("amount") == null ? null : rs.getObject("remaining", Long.class),
                        rs.getObject("pg_approved_at", LocalDateTime.class),
                        rs.getLong("in_day"), rs.getLong("total"),
                        rs.getBoolean("in_progress"), rs.getBoolean("cancel_failed")));
            });
        }
        return result;
    }
}
