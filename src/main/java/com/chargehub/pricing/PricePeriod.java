package com.chargehub.pricing;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalTime;

@Data
@TableName("price_period")
public class PricePeriod {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long planId;
    private String periodType;
    private LocalTime startTime;
    private LocalTime endTime;
    private BigDecimal electricityPrice;
    private BigDecimal servicePrice;
}
