package com.chargehub.wallet;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.chargehub.common.BizException;
import com.chargehub.common.ErrorCode;
import com.chargehub.common.NoGenerator;
import com.chargehub.common.PageResult;
import com.chargehub.wallet.WalletDtos.PayCallback;
import com.chargehub.wallet.WalletDtos.RechargeVO;
import com.chargehub.wallet.WalletDtos.TxnVO;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;

@Slf4j
@Service
@RequiredArgsConstructor
public class WalletService {

    public static final String TYPE_RECHARGE = "RECHARGE";
    public static final String TYPE_PAY = "PAY";
    /** 回调时间戳允许的误差，超出视为重放 */
    private static final Duration CALLBACK_WINDOW = Duration.ofMinutes(5);

    private final WalletMapper walletMapper;
    private final WalletTxnMapper txnMapper;
    private final RechargeOrderMapper rechargeMapper;
    private final PaySigner signer;

    public void openWallet(Long userId) {
        Wallet w = new Wallet();
        w.setUserId(userId);
        w.setBalance(BigDecimal.ZERO);
        w.setVersion(0);
        walletMapper.insert(w);
    }

    public BigDecimal balance(Long userId) {
        Wallet w = walletMapper.selectById(userId);
        if (w == null) {
            throw new BizException(ErrorCode.NOT_FOUND, "钱包不存在");
        }
        return w.getBalance();
    }

    public PageResult<TxnVO> txns(Long userId, int page, int size) {
        Page<WalletTxn> p = txnMapper.selectPage(Page.of(page, size), new LambdaQueryWrapper<WalletTxn>()
                .eq(WalletTxn::getUserId, userId).orderByDesc(WalletTxn::getId));
        return PageResult.of(p, TxnVO::of);
    }

    public RechargeVO createRecharge(Long userId, BigDecimal amount) {
        RechargeOrder o = new RechargeOrder();
        o.setTradeNo(NoGenerator.next("RC"));
        o.setUserId(userId);
        o.setAmount(amount);
        o.setStatus("PENDING");
        rechargeMapper.insert(o);
        return new RechargeVO(o.getTradeNo(), o.getAmount(), o.getStatus());
    }

    /**
     * 处理支付回调。渠道在没收到成功响应时会重试，所以同一笔回调可能来好几次，必须幂等：
     * 1. 验签，防伪造；校验时间戳，防重放
     * 2. 核对金额，防止被篡改成小金额
     * 3. 用 WHERE status = 'PENDING' 做条件更新，只有第一次能更新成功，后面的直接返回成功
     * 4. 加余额和记流水在同一事务；流水表 (type, biz_no) 唯一索引做最后兜底
     */
    @Transactional(rollbackFor = Exception.class)
    public void handlePayCallback(PayCallback cb) {
        Map<String, String> params = Map.of("tradeNo", cb.tradeNo(), "amount", cb.amount(),
                "channelTxnId", cb.channelTxnId(), "timestamp", cb.timestamp());
        if (!signer.verify(params, cb.sign())) {
            throw new BizException(ErrorCode.BAD_SIGNATURE);
        }
        long ts;
        try {
            ts = Long.parseLong(cb.timestamp());
        } catch (NumberFormatException e) {
            throw new BizException(ErrorCode.BAD_REQUEST, "timestamp 格式错误");
        }
        if (Duration.between(Instant.ofEpochSecond(ts), Instant.now()).abs().compareTo(CALLBACK_WINDOW) > 0) {
            throw new BizException(ErrorCode.BAD_SIGNATURE, "回调已过期");
        }
        RechargeOrder o = rechargeMapper.selectOne(new LambdaQueryWrapper<RechargeOrder>()
                .eq(RechargeOrder::getTradeNo, cb.tradeNo()));
        if (o == null) {
            throw new BizException(ErrorCode.NOT_FOUND, "充值单不存在");
        }
        if (o.getAmount().compareTo(new BigDecimal(cb.amount())) != 0) {
            log.error("回调金额不一致 tradeNo={} 订单={} 回调={}", cb.tradeNo(), o.getAmount(), cb.amount());
            throw new BizException(ErrorCode.BAD_REQUEST, "金额不一致");
        }
        if (rechargeMapper.markSuccess(cb.tradeNo(), cb.channelTxnId()) == 0) {
            log.info("重复回调，忽略 tradeNo={}", cb.tradeNo());
            return;
        }
        walletMapper.add(o.getUserId(), o.getAmount());
        insertTxn(o.getUserId(), TYPE_RECHARGE, o.getAmount(), cb.tradeNo());
    }

    /** 演示用：模拟支付渠道给自己发一个签好名的回调 */
    public PayCallback simulateChannelCallback(Long userId, String tradeNo) {
        RechargeOrder o = rechargeMapper.selectOne(new LambdaQueryWrapper<RechargeOrder>()
                .eq(RechargeOrder::getTradeNo, tradeNo).eq(RechargeOrder::getUserId, userId));
        if (o == null) {
            throw new BizException(ErrorCode.NOT_FOUND, "充值单不存在");
        }
        String amount = o.getAmount().toPlainString();
        String channelTxnId = "MOCK" + UUID.randomUUID().toString().replace("-", "").substring(0, 20);
        String timestamp = String.valueOf(Instant.now().getEpochSecond());
        String sign = signer.sign(Map.of("tradeNo", tradeNo, "amount", amount,
                "channelTxnId", channelTxnId, "timestamp", timestamp));
        return new PayCallback(tradeNo, amount, channelTxnId, timestamp, sign);
    }

    /** 订单支付扣款，在订单服务的事务里调用 */
    @Transactional(rollbackFor = Exception.class)
    public void payOrder(Long userId, String orderNo, BigDecimal amount) {
        if (walletMapper.deduct(userId, amount) == 0) {
            throw new BizException(ErrorCode.INSUFFICIENT_BALANCE);
        }
        insertTxn(userId, TYPE_PAY, amount.negate(), orderNo);
    }

    private void insertTxn(Long userId, String type, BigDecimal amount, String bizNo) {
        // 上一步的 UPDATE 已经锁住这行钱包，此时读到的余额就是本次变动后的余额
        BigDecimal after = walletMapper.selectById(userId).getBalance();
        WalletTxn t = new WalletTxn();
        t.setUserId(userId);
        t.setType(type);
        t.setAmount(amount);
        t.setBalanceAfter(after);
        t.setBizNo(bizNo);
        txnMapper.insert(t);
    }
}
