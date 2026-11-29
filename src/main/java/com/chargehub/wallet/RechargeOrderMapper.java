package com.chargehub.wallet;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Update;

@Mapper
public interface RechargeOrderMapper extends BaseMapper<RechargeOrder> {

    /** 状态机式更新：只有 PENDING 能变成 SUCCESS，返回 0 说明已经处理过（重复回调） */
    @Update("UPDATE recharge_order SET status = 'SUCCESS', channel_txn_id = #{channelTxnId}, paid_at = NOW() "
            + "WHERE trade_no = #{tradeNo} AND status = 'PENDING'")
    int markSuccess(@Param("tradeNo") String tradeNo, @Param("channelTxnId") String channelTxnId);
}
