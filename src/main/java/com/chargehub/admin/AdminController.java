package com.chargehub.admin;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.chargehub.admin.StatsDtos.DailyRow;
import com.chargehub.admin.StatsDtos.PeriodRow;
import com.chargehub.admin.StatsDtos.StationRankVO;
import com.chargehub.admin.StatsDtos.StatusRow;
import com.chargehub.common.PageResult;
import com.chargehub.common.Result;
import com.chargehub.infra.oplog.OpLog;
import com.chargehub.infra.oplog.OpLogMapper;
import com.chargehub.infra.oplog.OpLogRecord;
import com.chargehub.station.Station;
import com.chargehub.station.StationDtos.CreateChargerRequest;
import com.chargehub.station.StationDtos.CreateStationRequest;
import com.chargehub.station.StationService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.List;

/** 管理端：整个路径在 SecurityConfig 里限制为 ADMIN 角色 */
@Tag(name = "管理端")
@Validated
@RestController
@RequestMapping("/api/admin")
@RequiredArgsConstructor
public class AdminController {

    private final StationService stationService;
    private final StatsService statsService;
    private final OpLogMapper opLogMapper;

    @Operation(summary = "站点列表")
    @GetMapping("/stations")
    public Result<List<Station>> stations() {
        return Result.ok(stationService.listStations());
    }

    @Operation(summary = "新建站点（可同时建桩）")
    @PostMapping("/stations")
    @OpLog("新建站点")
    public Result<Long> createStation(@Valid @RequestBody CreateStationRequest req) {
        return Result.ok(stationService.createStation(req));
    }

    @Operation(summary = "站点营业 / 停业")
    @PostMapping("/stations/{id}/open")
    @OpLog("站点营业状态")
    public Result<Void> setOpen(@PathVariable Long id, @RequestParam boolean open) {
        stationService.setStationOpen(id, open);
        return Result.ok();
    }

    @Operation(summary = "给站点加桩")
    @PostMapping("/stations/{id}/chargers")
    @OpLog("新增充电桩")
    public Result<Long> addCharger(@PathVariable Long id, @Valid @RequestBody CreateChargerRequest req) {
        return Result.ok(stationService.addCharger(id, req));
    }

    @Operation(summary = "标记桩故障")
    @PostMapping("/chargers/{id}/fault")
    @OpLog("标记故障")
    public Result<Void> fault(@PathVariable Long id) {
        stationService.markFault(id);
        return Result.ok();
    }

    @Operation(summary = "故障桩恢复")
    @PostMapping("/chargers/{id}/recover")
    @OpLog("故障恢复")
    public Result<Void> recover(@PathVariable Long id) {
        stationService.recover(id);
        return Result.ok();
    }

    @Operation(summary = "每日营收", description = "按订单结束日期统计已支付订单")
    @GetMapping("/stats/daily")
    public Result<List<DailyRow>> daily(@RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                                        @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        return Result.ok(statsService.daily(from, to));
    }

    @Operation(summary = "站点排行", description = "按营收排序，含桩利用率")
    @GetMapping("/stats/stations")
    public Result<List<StationRankVO>> stationRank(
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(defaultValue = "10") @Min(1) @Max(100) int limit) {
        return Result.ok(statsService.stationRank(from, to, limit));
    }

    @Operation(summary = "峰谷时段电量分布")
    @GetMapping("/stats/periods")
    public Result<List<PeriodRow>> periods(@RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                                           @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        return Result.ok(statsService.byPeriod(from, to));
    }

    @Operation(summary = "桩状态汇总")
    @GetMapping("/stats/charger-status")
    public Result<List<StatusRow>> chargerStatus() {
        return Result.ok(statsService.chargerStatus());
    }

    @Operation(summary = "操作日志")
    @GetMapping("/op-logs")
    public Result<PageResult<OpLogRecord>> opLogs(@RequestParam(defaultValue = "1") @Min(1) int page,
                                                  @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        Page<OpLogRecord> p = opLogMapper.selectPage(Page.of(page, size),
                new LambdaQueryWrapper<OpLogRecord>().orderByDesc(OpLogRecord::getId));
        return Result.ok(PageResult.of(p, r -> r));
    }
}
