package com.chargehub.station;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Update;

@Mapper
public interface ChargerMapper extends BaseMapper<Charger> {

    /**
     * 状态 CAS：只有当前状态等于 from 时才改成 to，返回 1 表示抢到。
     * 这是防止“一个桩被两个人同时占用”的最后一道防线，即使分布式锁失效也不会出错。
     */
    @Update("UPDATE charger SET status = #{to}, version = version + 1, updated_at = NOW() "
            + "WHERE id = #{id} AND status = #{from}")
    int casStatus(@Param("id") Long id, @Param("from") ChargerStatus from, @Param("to") ChargerStatus to);
}
