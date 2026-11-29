package com.chargehub.order;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class OrderStatusTest {

    @Test
    void allowedTransitions() {
        assertThat(OrderStatus.CHARGING.canTransitTo(OrderStatus.PENDING_PAYMENT)).isTrue();
        assertThat(OrderStatus.PENDING_PAYMENT.canTransitTo(OrderStatus.PAID)).isTrue();
    }

    @Test
    void forbiddenTransitions() {
        assertThat(OrderStatus.CHARGING.canTransitTo(OrderStatus.PAID)).isFalse();      // 没结算不能付款
        assertThat(OrderStatus.PAID.canTransitTo(OrderStatus.PENDING_PAYMENT)).isFalse(); // 终态不能回退
        assertThat(OrderStatus.PAID.canTransitTo(OrderStatus.PAID)).isFalse();
    }
}
