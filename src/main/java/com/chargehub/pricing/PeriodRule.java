package com.chargehub.pricing;

import java.math.BigDecimal;
import java.time.LocalTime;

/**
 * 一个电价时段。endTime 为 00:00 表示到当天 24:00。
 *
 * @param type 尖峰平谷：SHARP / PEAK / FLAT / VALLEY
 */
public record PeriodRule(String type, LocalTime startTime, LocalTime endTime,
                         BigDecimal electricityPrice, BigDecimal servicePrice) {

    /** time 是否落在 [start, end) 内 */
    public boolean contains(LocalTime time) {
        boolean afterStart = !time.isBefore(startTime);
        return endTime.equals(LocalTime.MIDNIGHT) ? afterStart : afterStart && time.isBefore(endTime);
    }

    public static PeriodRule of(PricePeriod p) {
        return new PeriodRule(p.getPeriodType(), p.getStartTime(), p.getEndTime(),
                p.getElectricityPrice(), p.getServicePrice());
    }
}
