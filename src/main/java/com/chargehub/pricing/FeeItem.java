package com.chargehub.pricing;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/** 计费明细的一段：同一电价时段内的电量和费用 */
public record FeeItem(String periodType, LocalDateTime start, LocalDateTime end, BigDecimal energyKwh,
                      BigDecimal electricityPrice, BigDecimal servicePrice,
                      BigDecimal electricityFee, BigDecimal serviceFee) {
}
