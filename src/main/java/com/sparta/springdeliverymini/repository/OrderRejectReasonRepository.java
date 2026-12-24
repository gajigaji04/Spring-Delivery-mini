package com.sparta.springdeliverymini.repository;

import com.sparta.springdeliverymini.dto.OrderRejectReasonResponse;
import com.sparta.springdeliverymini.entity.OrderRejection;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.util.List;

// 공통코드에서 사용 중인 거절 사유를 읽는다. 관리자가 숨긴 사유가 바로 빠지도록 캐시하지 않는다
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
