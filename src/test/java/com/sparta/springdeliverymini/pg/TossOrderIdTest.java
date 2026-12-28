package com.sparta.springdeliverymini.pg;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class TossOrderIdTest {

    @Test
    void 발급한_주문번호는_그_주문의_것으로_확인된다() {
        String issued = TossOrderId.issue(15L);

        assertThat(TossOrderId.isIssuedByUs(issued)).isTrue();
        assertThat(TossOrderId.belongsTo(issued, 15L)).isTrue();
        assertThat(TossOrderId.belongsTo(issued, 1L)).isFalse();
        assertThat(TossOrderId.orderIdOf(issued)).isEqualTo(15L);
    }

    @Test
    void 같은_주문도_발급할_때마다_번호가_다르다() {
        assertThat(TossOrderId.issue(15L)).isNotEqualTo(TossOrderId.issue(15L));
    }

    @Test
    void 다른_서비스의_주문번호나_빈_값은_우리_것이_아니다() {
        for (String other : new String[]{null, "", "shop-15-0123456789abcdef", "order-15", "order-15-0123456789ABCDEF"}) {
            assertThat(TossOrderId.isIssuedByUs(other)).isFalse();
            assertThat(TossOrderId.belongsTo(other, 15L)).isFalse();
            assertThat(TossOrderId.orderIdOf(other)).isNull();
        }
    }

    @Test
    void long_범위를_넘는_주문_id는_null로_본다() {
        assertThat(TossOrderId.orderIdOf("order-9999999999999999999-0123456789abcdef")).isNull();
    }
}
