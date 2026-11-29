package com.chargehub.admin;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.chargehub.config.AppProperties;
import com.chargehub.order.ChargeOrder;
import com.chargehub.order.ChargeOrderMapper;
import com.chargehub.order.MeterSimulator;
import com.chargehub.order.OrderFeeItem;
import com.chargehub.order.OrderFeeItemMapper;
import com.chargehub.order.OrderStatus;
import com.chargehub.pricing.BillingResult;
import com.chargehub.pricing.FeeItem;
import com.chargehub.pricing.PricingService;
import com.chargehub.station.Charger;
import com.chargehub.station.ChargerMapper;
import com.chargehub.station.Station;
import com.chargehub.station.StationMapper;
import com.chargehub.user.SysUser;
import com.chargehub.user.SysUserMapper;
import com.chargehub.wallet.WalletMapper;
import com.chargehub.wallet.WalletService;
import com.chargehub.wallet.WalletTxn;
import com.chargehub.wallet.WalletTxnMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 演示数据：管理员、演示用户（各送 500 元余额），以及过去 30 天的历史订单（给统计接口用）。
 * 只在表为空时生成，重启不会重复插入。历史订单用固定随机种子，每次生成的结果一样。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class DemoDataInitializer implements ApplicationRunner {

    public static final String ADMIN_PHONE = "13800000000";
    public static final String ADMIN_PASSWORD = "Admin@123";
    public static final String DEMO_PHONE_PREFIX = "139000";
    public static final String DEMO_PASSWORD = "Demo@123";
    private static final BigDecimal GIFT = new BigDecimal("500.00");

    private final AppProperties props;
    private final SysUserMapper userMapper;
    private final WalletService walletService;
    private final WalletMapper walletMapper;
    private final WalletTxnMapper txnMapper;
    private final StationMapper stationMapper;
    private final ChargerMapper chargerMapper;
    private final ChargeOrderMapper orderMapper;
    private final OrderFeeItemMapper feeItemMapper;
    private final PricingService pricingService;
    private final PasswordEncoder passwordEncoder;
    private final TransactionTemplate tx;

    @Override
    public void run(ApplicationArguments args) {
        if (!props.demo().enabled()) {
            return;
        }
        List<Long> userIds = tx.execute(s -> seedUsers());
        tx.executeWithoutResult(s -> seedOrders(userIds));
    }

    private List<Long> seedUsers() {
        if (userMapper.selectCount(new LambdaQueryWrapper<SysUser>().eq(SysUser::getPhone, ADMIN_PHONE)) == 0) {
            createUser(ADMIN_PHONE, ADMIN_PASSWORD, "管理员", "ADMIN");
        }
        List<Long> ids = new ArrayList<>();
        for (int i = 1; i <= props.demo().seedUsers(); i++) {
            String phone = DEMO_PHONE_PREFIX + String.format("%05d", i);
            SysUser u = userMapper.selectOne(new LambdaQueryWrapper<SysUser>().eq(SysUser::getPhone, phone));
            ids.add(u != null ? u.getId() : createUser(phone, DEMO_PASSWORD, "演示用户" + i, "USER"));
        }
        return ids;
    }

    private Long createUser(String phone, String password, String nickname, String role) {
        SysUser u = new SysUser();
        u.setPhone(phone);
        u.setPasswordHash(passwordEncoder.encode(password));
        u.setNickname(nickname);
        u.setRole(role);
        u.setStatus(1);
        userMapper.insert(u);
        walletService.openWallet(u.getId());
        walletMapper.add(u.getId(), GIFT);
        WalletTxn t = new WalletTxn();
        t.setUserId(u.getId());
        t.setType(WalletService.TYPE_RECHARGE);
        t.setAmount(GIFT);
        t.setBalanceAfter(GIFT);
        t.setBizNo("SEED-" + u.getId());
        txnMapper.insert(t);
        return u.getId();
    }

    /**
     * 历史订单：开始时间按小时加权（早晚高峰和夜间多），直流桩充 20~70 分钟，交流桩充 1~8 小时。
     * 计费走和线上一样的 BillingCalculator，明细和总额能对上。这些订单不扣钱包余额，仅用于统计演示。
     */
    private void seedOrders(List<Long> userIds) {
        int n = props.demo().seedOrders();
        if (n <= 0 || userIds.isEmpty() || orderMapper.selectCount(null) > 0) {
            return;
        }
        Map<Long, Station> stations = stationMapper.selectList(null).stream()
                .collect(Collectors.toMap(Station::getId, Function.identity()));
        List<Charger> chargers = chargerMapper.selectList(null);
        int[] hourWeight = {3, 2, 2, 1, 1, 1, 2, 4, 6, 5, 4, 4, 5, 4, 4, 4, 5, 7, 8, 8, 7, 6, 5, 4};
        int weightSum = java.util.Arrays.stream(hourWeight).sum();
        Random rnd = new Random(42);
        LocalDate today = LocalDate.now();

        for (int i = 0; i < n; i++) {
            Charger c = chargers.get(rnd.nextInt(chargers.size()));
            Station s = stations.get(c.getStationId());
            int pick = rnd.nextInt(weightSum);
            int hour = 0;
            while (pick >= hourWeight[hour]) {
                pick -= hourWeight[hour++];
            }
            LocalDateTime start = today.minusDays(1 + rnd.nextInt(30)).atTime(hour, rnd.nextInt(60), rnd.nextInt(60));
            int minutes = "DC".equals(c.getType()) ? 20 + rnd.nextInt(51) : 60 + rnd.nextInt(421);
            LocalDateTime end = start.plusMinutes(minutes);
            if (!end.toLocalDate().isBefore(today)) {
                continue; // 只生成今天之前结束的订单
            }
            BillingResult bill = pricingService.bill(s.getPricePlanId(), start, end,
                    MeterSimulator.energy(c.getPowerKw(), start, end));

            ChargeOrder o = new ChargeOrder();
            o.setOrderNo(String.format("CO%s%06d", start.toLocalDate().toString().replace("-", ""), i));
            o.setUserId(userIds.get(rnd.nextInt(userIds.size())));
            o.setStationId(s.getId());
            o.setChargerId(c.getId());
            o.setStatus(OrderStatus.PAID.name());
            o.setStartTime(start);
            o.setEndTime(end);
            o.setEnergyKwh(bill.energyKwh());
            o.setElectricityFee(bill.electricityFee());
            o.setServiceFee(bill.serviceFee());
            o.setTotalAmount(bill.totalAmount());
            o.setPaidAt(end.plusMinutes(1));
            orderMapper.insert(o);
            for (FeeItem item : bill.items()) {
                OrderFeeItem fi = new OrderFeeItem();
                fi.setOrderId(o.getId());
                fi.setPeriodType(item.periodType());
                fi.setStartTime(item.start());
                fi.setEndTime(item.end());
                fi.setEnergyKwh(item.energyKwh());
                fi.setElectricityPrice(item.electricityPrice());
                fi.setServicePrice(item.servicePrice());
                fi.setElectricityFee(item.electricityFee());
                fi.setServiceFee(item.serviceFee());
                feeItemMapper.insert(fi);
            }
        }
        log.info("已生成历史订单 {} 条", orderMapper.selectCount(null));
    }
}
