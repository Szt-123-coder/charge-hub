package com.chargehub.order;

import com.chargehub.common.PageResult;
import com.chargehub.common.Result;
import com.chargehub.infra.idempotent.Idempotent;
import com.chargehub.order.OrderDtos.OrderVO;
import com.chargehub.order.OrderDtos.StartRequest;
import com.chargehub.order.OrderDtos.StopRequest;
import com.chargehub.security.SecurityUtils;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Pattern;
import lombok.RequiredArgsConstructor;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "充电订单")
@Validated
@RestController
@RequestMapping("/api/orders")
@RequiredArgsConstructor
public class ChargeOrderController {

    private final ChargeOrderService orderService;

    @Operation(summary = "开始充电", description = "需要请求头 Idempotency-Key")
    @PostMapping("/start")
    @Idempotent
    public Result<OrderVO> start(@Valid @RequestBody StartRequest req) {
        return Result.ok(orderService.start(SecurityUtils.currentUserId(), req.chargerId()));
    }

    @Operation(summary = "结束充电并结算")
    @PostMapping("/{orderNo}/stop")
    public Result<OrderVO> stop(@PathVariable String orderNo, @Valid @RequestBody(required = false) StopRequest req) {
        Integer minutes = req == null ? null : req.simulatedMinutes();
        return Result.ok(orderService.stop(SecurityUtils.currentUserId(), orderNo, minutes));
    }

    @Operation(summary = "钱包支付", description = "需要请求头 Idempotency-Key")
    @PostMapping("/{orderNo}/pay")
    @Idempotent
    public Result<OrderVO> pay(@PathVariable String orderNo) {
        return Result.ok(orderService.pay(SecurityUtils.currentUserId(), orderNo));
    }

    @Operation(summary = "订单详情", description = "含按电价时段拆分的计费明细")
    @GetMapping("/{orderNo}")
    public Result<OrderVO> detail(@PathVariable String orderNo) {
        return Result.ok(orderService.detail(SecurityUtils.currentUserId(), orderNo));
    }

    @Operation(summary = "我的订单")
    @GetMapping
    public Result<PageResult<OrderVO>> list(
            @RequestParam(required = false) @Pattern(regexp = "CHARGING|PENDING_PAYMENT|PAID") String status,
            @RequestParam(defaultValue = "1") @Min(1) int page,
            @RequestParam(defaultValue = "10") @Min(1) @Max(50) int size) {
        return Result.ok(orderService.list(SecurityUtils.currentUserId(), status, page, size));
    }
}
