package com.chargehub.order;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Update;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Mapper
public interface ChargeOrderMapper extends BaseMapper<ChargeOrder> {

    /** 结束充电：写入结算结果，同时把状态从 CHARGING 改为 PENDING_PAYMENT */
    @Update("UPDATE charge_order SET status = 'PENDING_PAYMENT', end_time = #{end}, energy_kwh = #{kwh}, "
            + "electricity_fee = #{elec}, service_fee = #{service}, total_amount = #{total}, updated_at = NOW() "
            + "WHERE id = #{id} AND status = 'CHARGING'")
    int settle(@Param("id") Long id, @Param("end") LocalDateTime end, @Param("kwh") BigDecimal kwh,
               @Param("elec") BigDecimal elec, @Param("service") BigDecimal service, @Param("total") BigDecimal total);

    @Update("UPDATE charge_order SET status = 'PAID', paid_at = NOW(), updated_at = NOW() "
            + "WHERE id = #{id} AND status = 'PENDING_PAYMENT'")
    int markPaid(@Param("id") Long id);
}
