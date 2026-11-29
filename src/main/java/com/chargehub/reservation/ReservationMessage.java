package com.chargehub.reservation;

/** 延迟队列里的消息体，只带单号，消费时以数据库为准 */
public record ReservationMessage(String reservationNo) {
}
