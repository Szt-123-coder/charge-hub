package com.chargehub.order;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.chargehub.common.BizException;
import com.chargehub.common.ErrorCode;
import com.chargehub.common.NoGenerator;
import com.chargehub.common.PageResult;
import com.chargehub.config.AppProperties;
import com.chargehub.infra.ChargerLock;
import com.chargehub.order.OrderDtos.FeeItemVO;
import com.chargehub.order.OrderDtos.OrderVO;
import com.chargehub.pricing.BillingResult;
import com.chargehub.pricing.FeeItem;
import com.chargehub.pricing.PricingService;
import com.chargehub.reservation.Reservation;
import com.chargehub.reservation.ReservationService;
import com.chargehub.station.Charger;
import com.chargehub.station.ChargerStatus;
import com.chargehub.station.Station;
import com.chargehub.station.StationService;
import com.chargehub.wallet.WalletService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDateTime;
import java.util.List;

@Slf4j
@Service
@RequiredArgsConstructor
public class ChargeOrderService {

    private final ChargeOrderMapper orderMapper;
    private final OrderFeeItemMapper feeItemMapper;
    private final StationService stationService;
    private final ReservationService reservationService;
    private final PricingService pricingService;
    private final WalletService walletService;
    private final ChargerLock chargerLock;
    private final TransactionTemplate tx;
    private final AppProperties props;

    /**
     * 开始充电（扫码插枪）。
     * 自己预约了这个桩：预约 PENDING → USED，桩 RESERVED → CHARGING；
     * 没预约：桩必须是 IDLE；被别人预约的桩会因为 CAS 失败而拒绝。
     */
    public OrderVO start(Long userId, Long chargerId) {
        Charger charger = stationService.getCharger(chargerId);
        Station station = stationService.getStation(charger.getStationId());
        if (station.getStatus() != 1) {
            throw new BizException(ErrorCode.STATION_CLOSED);
        }
        ChargeOrder order = chargerLock.runLocked(chargerId, () -> tx.execute(status -> {
            Reservation pending = reservationService.findPending(userId);
            Long reservationId = null;
            if (pending != null && pending.getChargerId().equals(chargerId)) {
                if (!reservationService.markUsed(pending)
                        || !stationService.changeChargerStatus(charger, ChargerStatus.RESERVED, ChargerStatus.CHARGING)) {
                    throw new BizException(ErrorCode.RESERVATION_NOT_PENDING);
                }
                reservationId = pending.getId();
            } else if (pending != null) {
                throw new BizException(ErrorCode.HAS_ACTIVE_RESERVATION, "你预约了其他桩，请先取消预约");
            } else if (!stationService.changeChargerStatus(charger, ChargerStatus.IDLE, ChargerStatus.CHARGING)) {
                throw new BizException(ErrorCode.CHARGER_UNAVAILABLE);
            }
            ChargeOrder o = new ChargeOrder();
            o.setOrderNo(NoGenerator.next("CO"));
            o.setUserId(userId);
            o.setStationId(charger.getStationId());
            o.setChargerId(chargerId);
            o.setReservationId(reservationId);
            o.setStatus(OrderStatus.CHARGING.name());
            o.setStartTime(LocalDateTime.now().withNano(0));
            try {
                orderMapper.insert(o);
            } catch (DuplicateKeyException e) {
                // uk_active_user：这个用户还有没结束或没支付的订单
                throw new BizException(ErrorCode.HAS_ACTIVE_ORDER);
            }
            return o;
        }));
        return OrderVO.of(order, List.of());
    }

    /**
     * 结束充电：读电表 → 按分时电价计费 → 写订单和计费明细 → 释放桩。全部在一个事务里。
     */
    @Transactional(rollbackFor = Exception.class)
    public OrderVO stop(Long userId, String orderNo, Integer simulatedMinutes) {
        ChargeOrder o = getOwned(userId, orderNo);
        checkTransition(o, OrderStatus.PENDING_PAYMENT);
        Charger charger = stationService.getCharger(o.getChargerId());
        Station station = stationService.getStation(o.getStationId());

        LocalDateTime end = LocalDateTime.now().withNano(0);
        if (simulatedMinutes != null) {
            if (!props.demo().enabled()) {
                throw new BizException(ErrorCode.FORBIDDEN, "simulatedMinutes 仅演示模式可用");
            }
            end = o.getStartTime().plusMinutes(simulatedMinutes);
        }
        if (!end.isAfter(o.getStartTime())) {
            end = o.getStartTime().plusSeconds(1);
        }
        BillingResult bill = pricingService.bill(station.getPricePlanId(), o.getStartTime(), end,
                MeterSimulator.energy(charger.getPowerKw(), o.getStartTime(), end));

        if (orderMapper.settle(o.getId(), end, bill.energyKwh(), bill.electricityFee(), bill.serviceFee(),
                bill.totalAmount()) == 0) {
            throw new BizException(ErrorCode.ORDER_STATUS_INVALID); // 并发的另一个结束请求先完成了
        }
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
        if (!stationService.changeChargerStatus(charger, ChargerStatus.CHARGING, ChargerStatus.IDLE)) {
            log.warn("结束充电时桩状态不是 CHARGING chargerId={} orderNo={}", charger.getId(), orderNo);
        }
        return detail(userId, orderNo);
    }

    /**
     * 钱包支付。改订单状态和扣款在同一个事务里，余额不足时整体回滚。
     *
     * <p>重复支付：markPaid 带 status = 'PENDING_PAYMENT' 条件，并发的多个请求只有一个能更新成功。
     * 没更新成功的请求要在<b>事务结束后</b>重新查订单：MySQL 默认的可重复读隔离级别下，事务内的普通 SELECT
     * 读的是事务开始时的快照，在事务里查会看到旧的 PENDING_PAYMENT，误判为失败。
     */
    public OrderVO pay(Long userId, String orderNo) {
        ChargeOrder o = getOwned(userId, orderNo);
        if (OrderStatus.PAID.name().equals(o.getStatus())) {
            return detail(userId, orderNo);
        }
        checkTransition(o, OrderStatus.PAID);
        Boolean paid = tx.execute(status -> {
            if (orderMapper.markPaid(o.getId()) == 0) {
                return false;
            }
            walletService.payOrder(userId, orderNo, o.getTotalAmount());
            return true;
        });
        if (!Boolean.TRUE.equals(paid)
                && !OrderStatus.PAID.name().equals(orderMapper.selectById(o.getId()).getStatus())) {
            throw new BizException(ErrorCode.ORDER_STATUS_INVALID);
        }
        return detail(userId, orderNo);
    }

    public OrderVO detail(Long userId, String orderNo) {
        ChargeOrder o = getOwned(userId, orderNo);
        List<FeeItemVO> items = feeItemMapper.selectList(new LambdaQueryWrapper<OrderFeeItem>()
                        .eq(OrderFeeItem::getOrderId, o.getId()).orderByAsc(OrderFeeItem::getStartTime))
                .stream().map(FeeItemVO::of).toList();
        return OrderVO.of(o, items);
    }

    public PageResult<OrderVO> list(Long userId, String status, int page, int size) {
        Page<ChargeOrder> p = orderMapper.selectPage(Page.of(page, size), new LambdaQueryWrapper<ChargeOrder>()
                .eq(ChargeOrder::getUserId, userId)
                .eq(status != null, ChargeOrder::getStatus, status)
                .orderByDesc(ChargeOrder::getId));
        return PageResult.of(p, o -> OrderVO.of(o, null));
    }

    private ChargeOrder getOwned(Long userId, String orderNo) {
        ChargeOrder o = orderMapper.selectOne(new LambdaQueryWrapper<ChargeOrder>()
                .eq(ChargeOrder::getOrderNo, orderNo));
        if (o == null || !o.getUserId().equals(userId)) {
            throw new BizException(ErrorCode.NOT_FOUND, "订单不存在");
        }
        return o;
    }

    private static void checkTransition(ChargeOrder o, OrderStatus target) {
        if (!OrderStatus.valueOf(o.getStatus()).canTransitTo(target)) {
            throw new BizException(ErrorCode.ORDER_STATUS_INVALID,
                    "订单当前状态 " + o.getStatus() + "，不能变为 " + target);
        }
    }
}
