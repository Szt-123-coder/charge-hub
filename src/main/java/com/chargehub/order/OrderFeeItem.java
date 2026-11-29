package com.chargehub.order;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Data
@TableName("order_fee_item")
public class OrderFeeItem {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long orderId;
    private String periodType;
    private LocalDateTime startTime;
    private LocalDateTime endTime;
    private BigDecimal energyKwh;
    private BigDecimal electricityPrice;
    private BigDecimal servicePrice;
    private BigDecimal electricityFee;
    private BigDecimal serviceFee;
}
