package com.sparta.springdeliverymini.entity;

import com.sparta.springdeliverymini.TestAddresses;
import com.sparta.springdeliverymini.exception.ErrorCode;
import com.sparta.springdeliverymini.exception.InvalidOrderStatusException;
import com.sparta.springdeliverymini.exception.InvalidRejectReasonException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class OrderRejectionTest {

    private static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 23, 18, 0);

    @Test
    void 결제완료_주문을_거절하면_취소_상태가_되고_사유가_남는다() {
        Order order = order(OrderStatus.PAYMENT_COMPLETED);

        order.reject(rejection("  닭이 떨어졌어요 "));

        assertThat(order.getStatus()).isEqualTo(OrderStatus.ORDER_CANCELLED);
        assertThat(order.getRejection().getReason()).isEqualTo("재료 소진");
        assertThat(order.getRejection().getDetail()).isEqualTo("닭이 떨어졌어요");
        assertThat(order.getRejection().getRejectedAt()).isEqualTo(NOW);
    }

    @ParameterizedTest
    @EnumSource(value = OrderStatus.class, names = "PAYMENT_COMPLETED", mode = EnumSource.Mode.EXCLUDE)
    void 수락_대기가_아닌_주문은_거절할_수_없고_상태도_사유도_바뀌지_않는다(OrderStatus status) {
        Order order = order(status);

        assertThatThrownBy(() -> order.reject(rejection(null)))
                .isInstanceOf(InvalidOrderStatusException.class)
                .extracting("code").isEqualTo(status == OrderStatus.ORDER_CANCELLED
                        ? ErrorCode.ORDER_ALREADY_CANCELLED : ErrorCode.INVALID_ORDER_STATUS);
        assertThat(order.getStatus()).isEqualTo(status);
        assertThat(order.getRejection()).isNull();
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"", "  "})
    void 기타_사유는_설명이_없으면_거절할_수_없다(String detail) {
        assertThatThrownBy(() -> new OrderRejection("ETC", "기타", detail, NOW))
                .isInstanceOf(InvalidRejectReasonException.class);
    }

    @Test
    void 설명은_100자까지이고_줄바꿈을_넣을_수_없다() {
        assertThat(rejection("가".repeat(100)).getDetail()).hasSize(100);
        assertThatThrownBy(() -> rejection("가".repeat(101))).isInstanceOf(InvalidRejectReasonException.class);
        assertThatThrownBy(() -> rejection("첫 줄\n둘째 줄")).isInstanceOf(InvalidRejectReasonException.class);
    }

    @Test
    void 알림에는_설명이_있으면_설명을_없으면_사유_이름을_쓴다() {
        assertThat(rejection("닭이 떨어졌어요").summary()).isEqualTo("닭이 떨어졌어요");
        assertThat(rejection(null).summary()).isEqualTo("재료 소진");
    }

    private static OrderRejection rejection(String detail) {
        return new OrderRejection("SOLD_OUT", "재료 소진", detail, NOW);
    }

    private static Order order(OrderStatus status) {
        User owner = new User("owner1", "pw", Role.OWNER);
        return new Order(new User("customer1", "pw", Role.CUSTOMER), new Store("치킨집", owner), TestAddresses.seoul(), status);
    }
}
