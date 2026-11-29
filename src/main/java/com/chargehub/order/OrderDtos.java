package com.chargehub.order;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

public final class OrderDtos {

    private OrderDtos() {
    }

    public record StartRequest(@NotNull Long chargerId) {
    }

    /**
     * @param simulatedMinutes 仅演示模式有效：假装已经充了这么多分钟，用于演示跨时段计费
     */
    public record StopRequest(@Min(1) @Max(1440) Integer simulatedMinutes) {
    }

    public record FeeItemVO(String periodType, LocalDateTime startTime, LocalDateTime endTime,
                            BigDecimal energyKwh, BigDecimal electricityPrice, BigDecimal servicePrice,
                            BigDecimal electricityFee, BigDecimal serviceFee) {
        static FeeItemVO of(OrderFeeItem i) {
            return new FeeItemVO(i.getPeriodType(), i.getStartTime(), i.getEndTime(), i.getEnergyKwh(),
                    i.getElectricityPrice(), i.getServicePrice(), i.getElectricityFee(), i.getServiceFee());
        }
    }

    public record OrderVO(String orderNo, Long stationId, Long chargerId, String status,
                          LocalDateTime startTime, LocalDateTime endTime, BigDecimal energyKwh,
                          BigDecimal electricityFee, BigDecimal serviceFee, BigDecimal totalAmount,
                          LocalDateTime paidAt, List<FeeItemVO> feeItems) {
        static OrderVO of(ChargeOrder o, List<FeeItemVO> items) {
            return new OrderVO(o.getOrderNo(), o.getStationId(), o.getChargerId(), o.getStatus(),
                    o.getStartTime(), o.getEndTime(), o.getEnergyKwh(), o.getElectricityFee(), o.getServiceFee(),
                    o.getTotalAmount(), o.getPaidAt(), items);
        }
    }
}
