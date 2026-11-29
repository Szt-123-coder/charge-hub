package com.chargehub.admin;

import com.chargehub.admin.StatsDtos.DailyRow;
import com.chargehub.admin.StatsDtos.PeriodRow;
import com.chargehub.admin.StatsDtos.StationRow;
import com.chargehub.admin.StatsDtos.StatusRow;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDateTime;
import java.util.List;

@Mapper
public interface StatsMapper {

    List<DailyRow> daily(@Param("from") LocalDateTime from, @Param("to") LocalDateTime to);

    List<StationRow> stationRank(@Param("from") LocalDateTime from, @Param("to") LocalDateTime to,
                                 @Param("limit") int limit);

    List<PeriodRow> byPeriod(@Param("from") LocalDateTime from, @Param("to") LocalDateTime to);

    List<StatusRow> chargerStatus();
}
