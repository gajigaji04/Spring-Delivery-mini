package com.sparta.springdeliverymini.repository;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.List;

// 정산 대사용 조회 (V34) — 결제·환불 원장으로 다시 계산한 금액과 정산 기록을 나란히 가져옴
// 집계 코드(PaymentRepository.findSettlementTargets·SettlementTotals)를 일부러 쓰지 않음:
//   같은 조회를 쓰면 그 조회가 결제를 빠뜨렸을 때 대사도 똑같이 빠뜨려 "일치"로 나옴
//   (실제로 V21 부분 환불 추가 때 집계 조회의 상태 조건이 빠져 판매가 누락된 적이 있음)
@Repository
@RequiredArgsConstructor
public class SettlementLedgerRepository {

    private final NamedParameterJdbcTemplate jdbc;

    public record Sum(long count, long amount, long fee, long settlement) {
    }

    // settled == false면 판매는 있는데 정산 행이 없음
    //   ledgerSales·recordedSales: 결제 합계 · 정산에 적힌 판매
    //   ledgerRefunds·recordedRefunds: 이 정산에 연결된 환불 합계 · 정산에 적힌 환불
    //   ledgerCarriedIn·recordedCarriedIn: 연결된 앞 정산의 이월액 합계 · 정산에 적힌 이월받은 금액
    public record StoreDay(long storeId, boolean settled, Sum ledgerSales, Sum recordedSales, Sum ledgerRefunds,
                           Sum recordedRefunds, long ledgerCarriedIn, long recordedCarriedIn) {
    }

    public record UndeductedRefund(long storeId, LocalDate refundDate, long count, long settlementAmount) {
    }

    // 쿼리 하나로 읽음 → 읽는 사이 정산이 새로 생겨도 한 시점의 값끼리 비교
    public List<StoreDay> findStoreDays(LocalDate date) {
        return jdbc.query("""
                WITH sales AS (
                    SELECT o.store_id, count(*) AS cnt, sum(p.amount) AS amount, sum(p.fee_amount) AS fee,
                           sum(p.settlement_amount) AS settlement
                    FROM orders o JOIN payments p ON p.order_id = o.id
                    WHERE o.status = 'DELIVERY_COMPLETED' AND p.status <> 'CANCELLED'
                      AND o.delivered_at >= :start AND o.delivered_at < :end
                    GROUP BY o.store_id),
                day AS (SELECT * FROM settlements WHERE settlement_date = :date)
                SELECT coalesce(s.store_id, l.store_id) AS store_id, s.id IS NOT NULL AS settled,
                       l.cnt AS l_cnt, l.amount AS l_amount, l.fee AS l_fee, l.settlement AS l_settlement,
                       s.payment_count AS s_cnt, s.total_amount AS s_amount, s.total_fee AS s_fee,
                       s.sales_settlement_amount AS s_settlement,
                       r.cnt AS r_cnt, r.amount AS r_amount, r.fee AS r_fee, r.settlement AS r_settlement,
                       s.refund_count AS sr_cnt, s.refund_amount AS sr_amount, s.refund_fee AS sr_fee,
                       s.refund_settlement_amount AS sr_settlement,
                       c.amount AS carried_in, s.carried_in_amount AS s_carried_in
                FROM sales l
                FULL JOIN day s ON s.store_id = l.store_id
                LEFT JOIN LATERAL (
                    SELECT count(*) AS cnt, sum(pr.amount) AS amount, sum(pr.fee_amount) AS fee,
                           sum(pr.settlement_amount) AS settlement
                    FROM settlement_refunds sr JOIN payment_refunds pr ON pr.id = sr.payment_refund_id
                    WHERE sr.settlement_id = s.id) r ON true
                LEFT JOIN LATERAL (
                    SELECT sum(f.carried_out_amount) AS amount
                    FROM settlement_carryovers sc JOIN settlements f ON f.id = sc.from_settlement_id
                    WHERE sc.to_settlement_id = s.id) c ON true
                ORDER BY 1
                """, new MapSqlParameterSource().addValue("date", date)
                .addValue("start", date.atStartOfDay()).addValue("end", date.plusDays(1).atStartOfDay()),
                (rs, i) -> new StoreDay(rs.getLong("store_id"), rs.getBoolean("settled"), sum(rs, "l"), sum(rs, "s"),
                        sum(rs, "r"), sum(rs, "sr"), rs.getLong("carried_in"), rs.getLong("s_carried_in")));
    }

    // date보다 앞 날짜에 환불됐는데 아직 어떤 정산에서도 차감되지 않은 환불 (매장·환불일별)
    // 환불일 정산에서 놓쳤어도 다음 날 정산에서는 차감돼야 하므로, date의 정산까지 끝났다면 하나도 없어야 함
    public List<UndeductedRefund> findRefundsNotDeductedBefore(LocalDate date) {
        return jdbc.query("""
                SELECT o.store_id, r.refunded_at::date AS refund_date, count(*) AS cnt, sum(r.settlement_amount) AS amount
                FROM payment_refunds r
                JOIN payments p ON p.id = r.payment_id
                JOIN orders o ON o.id = p.order_id
                WHERE r.refunded_at < :end
                  AND NOT EXISTS (SELECT 1 FROM settlement_refunds s WHERE s.payment_refund_id = r.id)
                GROUP BY o.store_id, r.refunded_at::date
                ORDER BY 1, 2
                """, new MapSqlParameterSource("end", date.atStartOfDay()),
                (rs, i) -> new UndeductedRefund(rs.getLong("store_id"), rs.getObject("refund_date", LocalDate.class),
                        rs.getLong("cnt"), rs.getLong("amount")));
    }

    // 한쪽에 행이 없으면 NULL → 0
    private static Sum sum(ResultSet rs, String prefix) throws SQLException {
        return new Sum(rs.getLong(prefix + "_cnt"), rs.getLong(prefix + "_amount"), rs.getLong(prefix + "_fee"),
                rs.getLong(prefix + "_settlement"));
    }
}
