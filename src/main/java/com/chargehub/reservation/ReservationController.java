package com.chargehub.reservation;

import com.chargehub.common.Result;
import com.chargehub.infra.ratelimit.RateLimit;
import com.chargehub.reservation.ReservationDtos.ReservationVO;
import com.chargehub.reservation.ReservationDtos.ReserveRequest;
import com.chargehub.security.SecurityUtils;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "预约")
@RestController
@RequestMapping("/api/reservations")
@RequiredArgsConstructor
public class ReservationController {

    private final ReservationService reservationService;

    @Operation(summary = "预约充电桩", description = "保留一段时间，超时未开始充电自动取消")
    @PostMapping
    @RateLimit(name = "reserve", permits = 10, windowSeconds = 60)
    public Result<ReservationVO> reserve(@Valid @RequestBody ReserveRequest req) {
        return Result.ok(reservationService.reserve(SecurityUtils.currentUserId(), req.chargerId()));
    }

    @Operation(summary = "当前进行中的预约", description = "没有则 data 为 null")
    @GetMapping("/current")
    public Result<ReservationVO> current() {
        return Result.ok(reservationService.current(SecurityUtils.currentUserId()));
    }

    @Operation(summary = "取消预约")
    @PostMapping("/{reservationNo}/cancel")
    public Result<Void> cancel(@PathVariable String reservationNo) {
        reservationService.cancel(SecurityUtils.currentUserId(), reservationNo);
        return Result.ok();
    }
}
