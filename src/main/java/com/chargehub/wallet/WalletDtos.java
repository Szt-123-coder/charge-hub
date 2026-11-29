package com.chargehub.wallet;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import java.math.BigDecimal;
import java.time.LocalDateTime;

public final class WalletDtos {

    private WalletDtos() {
    }

    public record WalletVO(BigDecimal balance) {
    }

    public record TxnVO(String type, BigDecimal amount, BigDecimal balanceAfter, String bizNo, LocalDateTime createdAt) {
        static TxnVO of(WalletTxn t) {
            return new TxnVO(t.getType(), t.getAmount(), t.getBalanceAfter(), t.getBizNo(), t.getCreatedAt());
        }
    }

    public record RechargeRequest(
            @NotNull @DecimalMin("1.00") @DecimalMax("5000.00") @Digits(integer = 4, fraction = 2) BigDecimal amount) {
    }

    public record RechargeVO(String tradeNo, BigDecimal amount, String status) {
    }

    /** 支付渠道回调的报文 */
    public record PayCallback(
            @NotBlank String tradeNo,
            @NotBlank String amount,
            @NotBlank String channelTxnId,
            @NotBlank String timestamp,
            @NotBlank String sign) {
    }
}
