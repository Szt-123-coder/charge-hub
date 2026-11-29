package com.chargehub.wallet;

import com.chargehub.common.BizException;
import com.chargehub.common.ErrorCode;
import com.chargehub.common.PageResult;
import com.chargehub.common.Result;
import com.chargehub.config.AppProperties;
import com.chargehub.security.SecurityUtils;
import com.chargehub.wallet.WalletDtos.PayCallback;
import com.chargehub.wallet.WalletDtos.RechargeRequest;
import com.chargehub.wallet.WalletDtos.RechargeVO;
import com.chargehub.wallet.WalletDtos.TxnVO;
import com.chargehub.wallet.WalletDtos.WalletVO;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import lombok.RequiredArgsConstructor;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "钱包")
@Validated
@RestController
@RequiredArgsConstructor
public class WalletController {

    private final WalletService walletService;
    private final AppProperties props;

    @Operation(summary = "查询余额")
    @GetMapping("/api/wallet")
    public Result<WalletVO> wallet() {
        return Result.ok(new WalletVO(walletService.balance(SecurityUtils.currentUserId())));
    }

    @Operation(summary = "钱包流水")
    @GetMapping("/api/wallet/txns")
    public Result<PageResult<TxnVO>> txns(@RequestParam(defaultValue = "1") @Min(1) int page,
                                          @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return Result.ok(walletService.txns(SecurityUtils.currentUserId(), page, size));
    }

    @Operation(summary = "创建充值单")
    @PostMapping("/api/wallet/recharges")
    public Result<RechargeVO> recharge(@Valid @RequestBody RechargeRequest req) {
        return Result.ok(walletService.createRecharge(SecurityUtils.currentUserId(), req.amount()));
    }

    @Operation(summary = "【演示】模拟渠道支付成功", description = "生成一个签好名的回调报文并立即处理，等同于渠道回调")
    @PostMapping("/api/wallet/recharges/{tradeNo}/simulate-pay")
    public Result<PayCallback> simulatePay(@PathVariable String tradeNo) {
        if (!props.demo().enabled()) {
            throw new BizException(ErrorCode.FORBIDDEN, "仅演示模式可用");
        }
        PayCallback cb = walletService.simulateChannelCallback(SecurityUtils.currentUserId(), tradeNo);
        walletService.handlePayCallback(cb);
        return Result.ok(cb);
    }

    /** 支付渠道回调：不需要登录，靠签名鉴权 */
    @Operation(summary = "支付渠道回调")
    @PostMapping("/api/pay/callback")
    public Result<Void> callback(@Valid @RequestBody PayCallback cb) {
        walletService.handlePayCallback(cb);
        return Result.ok();
    }
}
