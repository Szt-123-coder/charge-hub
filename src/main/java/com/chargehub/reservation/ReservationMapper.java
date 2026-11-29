package com.chargehub.reservation;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.util.List;

@Mapper
public interface ReservationMapper extends BaseMapper<Reservation> {

    @Update("UPDATE reservation SET status = #{to}, updated_at = NOW() WHERE id = #{id} AND status = #{from}")
    int casStatus(@Param("id") Long id, @Param("from") ReservationStatus from, @Param("to") ReservationStatus to);

    /**
     * 超时取消：除了状态，还要求确实已经到期（留 5 秒余量，消息可能比 expire_at 早几毫秒到）。
     * 这样即使用户在最后一秒开始充电、或者同一条消息被投递两次，也不会误取消。
     */
    @Update("UPDATE reservation SET status = 'EXPIRED', updated_at = NOW() "
            + "WHERE id = #{id} AND status = 'PENDING' AND expire_at <= DATE_ADD(NOW(), INTERVAL 5 SECOND)")
    int expire(@Param("id") Long id);

    /** 补偿任务用：走 idx_status_expire 索引 */
    @Select("SELECT id, reservation_no, user_id, charger_id, status, expire_at, created_at, updated_at "
            + "FROM reservation WHERE status = 'PENDING' AND expire_at < #{before} ORDER BY expire_at LIMIT #{limit}")
    List<Reservation> findOverdue(@Param("before") java.time.LocalDateTime before, @Param("limit") int limit);
}
