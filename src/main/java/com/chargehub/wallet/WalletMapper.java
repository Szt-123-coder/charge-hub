package com.chargehub.wallet;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Update;

import java.math.BigDecimal;

@Mapper
public interface WalletMapper extends BaseMapper<Wallet> {

    /**
     * 扣款：余额判断和扣减在一条 UPDATE 里完成，InnoDB 行锁保证并发下不会扣成负数。
     * 不用“先查余额、再在 Java 里判断、再更新”，那样两个请求会同时通过判断。
     */
    @Update("UPDATE wallet SET balance = balance - #{amount}, version = version + 1 "
            + "WHERE user_id = #{userId} AND balance >= #{amount}")
    int deduct(@Param("userId") Long userId, @Param("amount") BigDecimal amount);

    @Update("UPDATE wallet SET balance = balance + #{amount}, version = version + 1 WHERE user_id = #{userId}")
    int add(@Param("userId") Long userId, @Param("amount") BigDecimal amount);
}
