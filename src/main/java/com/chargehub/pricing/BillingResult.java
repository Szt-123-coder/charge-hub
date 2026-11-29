package com.chargehub.pricing;

import java.math.BigDecimal;
import java.util.List;

public record BillingResult(BigDecimal energyKwh, BigDecimal electricityFee, BigDecimal serviceFee,
                            BigDecimal totalAmount, List<FeeItem> items) {
}
