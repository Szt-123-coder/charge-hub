package com.chargehub.station;

import com.chargehub.common.Result;
import com.chargehub.infra.ratelimit.RateLimit;
import com.chargehub.station.StationDtos.NearbyStationVO;
import com.chargehub.station.StationDtos.StationDetailVO;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import lombok.RequiredArgsConstructor;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@Tag(name = "充电站")
@Validated
@RestController
@RequestMapping("/api/stations")
@RequiredArgsConstructor
public class StationController {

    private final StationService stationService;

    @Operation(summary = "附近的充电站", description = "按距离由近到远，返回各类型空闲桩数")
    @GetMapping("/nearby")
    @RateLimit(name = "nearby", permits = 60, windowSeconds = 60)
    public Result<List<NearbyStationVO>> nearby(
            @RequestParam @DecimalMin("-180") @DecimalMax("180") double lng,
            @RequestParam @DecimalMin("-90") @DecimalMax("90") double lat,
            @RequestParam(defaultValue = "5") @DecimalMin("0.1") @DecimalMax("50") double radiusKm,
            @RequestParam(defaultValue = "20") @Min(1) @Max(50) int limit) {
        return Result.ok(stationService.nearby(lng, lat, radiusKm, limit));
    }

    @Operation(summary = "充电站详情", description = "含分时电价和每个桩的状态")
    @GetMapping("/{id}")
    public Result<StationDetailVO> detail(@PathVariable Long id) {
        return Result.ok(stationService.detail(id));
    }
}
