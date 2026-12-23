package com.sparta.springdeliverymini.repository;

import com.sparta.springdeliverymini.dto.OrderRejectReasonResponse;
import com.sparta.springdeliverymini.entity.OrderRejection;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.util.List;

// 주문 거절 사유 조회 — 공통코드(V26)에서 사용 중인 것만
// 공통코드를 바꾸는 쪽은 운영 관리 모듈(backoffice)뿐이라 여기서는 엔티티 없이 읽기만 함
// 캐시하지 않음: 관리자가 숨긴 사유가 바로 빠져야 하고, 거절은 드물며 몇 행짜리 PK 조회라 부담이 없음
@Repository
@RequiredArgsConstructor
public class OrderRejectReasonRepository {

    private final JdbcClient jdbcClient;

    public List<OrderRejectReasonResponse> findEnabled() {
        return jdbcClient.sql("""
                        SELECT code, name FROM common_codes
                         WHERE group_code = 'ORDER_REJECT_REASON' AND enabled
                         ORDER BY sort_order, code
                        """)
                .query((rs, rowNum) -> new OrderRejectReasonResponse(rs.getString("code"), rs.getString("name"),
                        OrderRejection.ETC.equals(rs.getString("code"))))
                .list();
    }
}
