package com.chargehub.admin;

import com.chargehub.admin.StatsDtos.DailyRow;
import com.chargehub.admin.StatsDtos.PeriodRow;
import com.chargehub.admin.StatsDtos.StationRankVO;
import com.chargehub.admin.StatsDtos.StatusRow;
import com.chargehub.common.BizException;
import com.chargehub.common.ErrorCode;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

@Service
@RequiredArgsConstructor
public class StatsService {

    private static final int MAX_DAYS = 92;

    private final StatsMapper statsMapper;

    public List<DailyRow> daily(LocalDate from, LocalDate to) {
        checkRange(from, to);
        return statsMapper.daily(from.atStartOfDay(), to.plusDays(1).atStartOfDay());
    }

    public List<StationRankVO> stationRank(LocalDate from, LocalDate to, int limit) {
        checkRange(from, to);
        LocalDateTime start = from.atStartOfDay();
        LocalDateTime end = to.plusDays(1).atStartOfDay();
        long rangeSeconds = Duration.between(start, end).getSeconds();
        return statsMapper.stationRank(start, end, limit).stream().map(r -> {
            BigDecimal util = BigDecimal.valueOf(r.chargingSeconds())
                    .divide(BigDecimal.valueOf(r.chargers() * rangeSeconds), 4, RoundingMode.HALF_UP);
            return new StationRankVO(r.stationId(), r.stationName(), r.orders(), r.energyKwh(), r.revenue(),
                    r.chargers(), util);
        }).toList();
    }

    public List<PeriodRow> byPeriod(LocalDate from, LocalDate to) {
        checkRange(from, to);
        return statsMapper.byPeriod(from.atStartOfDay(), to.plusDays(1).atStartOfDay());
    }

    public List<StatusRow> chargerStatus() {
        return statsMapper.chargerStatus();
    }

    /** 限制统计跨度，防止一次查询扫太多数据；更长的区间应该查预聚合的日报表 */
    private static void checkRange(LocalDate from, LocalDate to) {
        if (from.isAfter(to)) {
            throw new BizException(ErrorCode.BAD_REQUEST, "开始日期不能晚于结束日期");
        }
        if (from.plusDays(MAX_DAYS).isBefore(to)) {
            throw new BizException(ErrorCode.BAD_REQUEST, "统计区间不能超过 " + MAX_DAYS + " 天");
        }
    }
}
