package com.chargehub.reservation;

/**
 * PENDING（保留中）→ USED（已开始充电）/ CANCELLED（用户取消）/ EXPIRED（超时未到）。
 * 后三个都是终态。
 */
public enum ReservationStatus {
    PENDING, USED, CANCELLED, EXPIRED
}
