package com.chargehub.station;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.Collection;
import java.util.List;

@Mapper
public interface StationMapper extends BaseMapper<Station> {

    /** 各站点各状态的桩数，一次查出，避免对每个站点单独 COUNT（N+1 查询） */
    @Select("""
            <script>
            SELECT station_id, type, status, COUNT(*) AS cnt FROM charger
            WHERE station_id IN
            <foreach collection="ids" item="id" open="(" separator="," close=")">#{id}</foreach>
            GROUP BY station_id, type, status
            </script>
            """)
    List<ChargerCountRow> countChargers(@Param("ids") Collection<Long> ids);

    record ChargerCountRow(Long stationId, String type, String status, Long cnt) {
    }
}
