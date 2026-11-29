package com.chargehub.order;

import java.util.Set;

/**
 * 订单状态机：CHARGING（充电中）→ PENDING_PAYMENT（待支付）→ PAID（已支付）。
 * 每个状态声明自己能去往哪些状态，代码里改状态前先校验，数据库更新再带上旧状态条件。
 */
public enum OrderStatus {
    PAID(Set.of()),
    PENDING_PAYMENT(Set.of(PAID)),
    CHARGING(Set.of(PENDING_PAYMENT));

    private final Set<OrderStatus> next;

    OrderStatus(Set<OrderStatus> next) {
        this.next = next;
    }

    public boolean canTransitTo(OrderStatus target) {
        return next.contains(target);
    }
}
