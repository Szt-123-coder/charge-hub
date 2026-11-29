package com.chargehub.reservation;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.chargehub.common.BizException;
import com.chargehub.common.ErrorCode;
import com.chargehub.common.NoGenerator;
import com.chargehub.config.AppProperties;
import com.chargehub.config.RabbitConfig;
import com.chargehub.infra.ChargerLock;
import com.chargehub.infra.RedisKeys;
import com.chargehub.reservation.ReservationDtos.ReservationVO;
import com.chargehub.station.Charger;
import com.chargehub.station.ChargerStatus;
import com.chargehub.station.Station;
import com.chargehub.station.StationService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;

@Slf4j
@Service
@RequiredArgsConstructor
public class ReservationService {

    private final ReservationMapper reservationMapper;
    private final StationService stationService;
    private final ChargerLock chargerLock;
    private final TransactionTemplate tx;
    private final RabbitTemplate rabbitTemplate;
    private final StringRedisTemplate redis;
    private final AppProperties props;

    /**
     * 预约一个桩。并发控制分三层：
     * <ol>
     *   <li>Redisson 锁住这个桩：同一时刻只有一个请求进入后面的逻辑，抢不到的立即失败，减轻数据库压力</li>
     *   <li>桩状态 CAS：UPDATE ... WHERE status = 'IDLE'，锁失效（如 Redis 主从切换丢锁）时依然正确</li>
     *   <li>唯一索引：pending_user_id 保证一个用户只有一个进行中的预约</li>
     * </ol>
     * 注意加锁范围必须包住整个事务：如果先释放锁再提交事务，下一个请求可能读到未提交前的旧状态。
     */
    public ReservationVO reserve(Long userId, Long chargerId) {
        Charger charger = stationService.getCharger(chargerId);
        Station station = stationService.getStation(charger.getStationId());
        if (station.getStatus() != 1) {
            throw new BizException(ErrorCode.STATION_CLOSED);
        }
        Reservation r = chargerLock.runLocked(chargerId, () -> tx.execute(status -> {
            if (!stationService.changeChargerStatus(charger, ChargerStatus.IDLE, ChargerStatus.RESERVED)) {
                throw new BizException(ErrorCode.CHARGER_UNAVAILABLE);
            }
            Reservation res = new Reservation();
            res.setReservationNo(NoGenerator.next("RS"));
            res.setUserId(userId);
            res.setChargerId(chargerId);
            res.setStatus(ReservationStatus.PENDING.name());
            res.setExpireAt(LocalDateTime.now().plus(props.reservation().holdTime()).withNano(0));
            try {
                reservationMapper.insert(res);
            } catch (DuplicateKeyException e) {
                // 抛异常让事务回滚，桩状态也随之恢复
                throw new BizException(ErrorCode.HAS_ACTIVE_RESERVATION);
            }
            sendDelayMessageAfterCommit(res.getReservationNo());
            return res;
        }));
        return toVO(r, charger);
    }

    /**
     * 消息在事务提交后再发：如果在事务里发，消费者可能在提交前就收到消息、查不到预约。
     * 发送失败只记日志，由 ReservationCompensationJob 兜底扫描超时预约。
     */
    private void sendDelayMessageAfterCommit(String reservationNo) {
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                try {
                    rabbitTemplate.convertAndSend(RabbitConfig.DELAY_EXCHANGE, RabbitConfig.ROUTING_KEY,
                            new ReservationMessage(reservationNo));
                } catch (Exception e) {
                    log.error("预约延迟消息发送失败，等待补偿任务处理 reservationNo={}", reservationNo, e);
                }
            }
        });
    }

    public void cancel(Long userId, String reservationNo) {
        Reservation r = getOwned(userId, reservationNo);
        if (!ReservationStatus.PENDING.name().equals(r.getStatus())) {
            throw new BizException(ErrorCode.RESERVATION_NOT_PENDING);
        }
        String countKey = RedisKeys.cancelCount(userId, LocalDate.now().toString());
        String used = redis.opsForValue().get(countKey);
        if (used != null && Integer.parseInt(used) >= props.reservation().maxCancelsPerDay()) {
            throw new BizException(ErrorCode.TOO_MANY_CANCELS);
        }
        Charger charger = stationService.getCharger(r.getChargerId());
        tx.executeWithoutResult(status -> {
            if (reservationMapper.casStatus(r.getId(), ReservationStatus.PENDING, ReservationStatus.CANCELLED) == 0) {
                throw new BizException(ErrorCode.RESERVATION_NOT_PENDING);
            }
            releaseCharger(charger, reservationNo);
        });
        Long n = redis.opsForValue().increment(countKey);
        if (n != null && n == 1L) {
            // 计数到当天结束为止
            redis.expire(countKey, Duration.between(LocalDateTime.now(), LocalDate.now().plusDays(1).atStartOfDay()));
        }
    }

    /**
     * 超时取消，延迟消息和补偿任务都调这个方法。幂等：已经不是 PENDING 的直接跳过。
     *
     * @return 是否真的取消了
     */
    public boolean expire(String reservationNo) {
        Reservation r = reservationMapper.selectOne(new LambdaQueryWrapper<Reservation>()
                .eq(Reservation::getReservationNo, reservationNo));
        if (r == null || !ReservationStatus.PENDING.name().equals(r.getStatus())) {
            return false;
        }
        Charger charger = stationService.getCharger(r.getChargerId());
        Boolean done = tx.execute(status -> {
            if (reservationMapper.expire(r.getId()) == 0) {
                return false;
            }
            releaseCharger(charger, reservationNo);
            return true;
        });
        if (Boolean.TRUE.equals(done)) {
            log.info("预约超时已取消 reservationNo={} chargerId={}", reservationNo, charger.getId());
        }
        return Boolean.TRUE.equals(done);
    }

    private void releaseCharger(Charger charger, String reservationNo) {
        if (!stationService.changeChargerStatus(charger, ChargerStatus.RESERVED, ChargerStatus.IDLE)) {
            // 正常不会走到这里；出现说明状态不一致，记录下来人工排查，但不影响预约本身的取消
            log.warn("释放桩时状态不是 RESERVED chargerId={} reservationNo={}", charger.getId(), reservationNo);
        }
    }

    public ReservationVO current(Long userId) {
        Reservation r = findPending(userId);
        return r == null ? null : toVO(r, stationService.getCharger(r.getChargerId()));
    }

    public Reservation findPending(Long userId) {
        return reservationMapper.selectOne(new LambdaQueryWrapper<Reservation>()
                .eq(Reservation::getUserId, userId).eq(Reservation::getStatus, ReservationStatus.PENDING.name()));
    }

    /** 开始充电时把预约标记为已使用，在订单服务的事务里调用 */
    public boolean markUsed(Reservation r) {
        return reservationMapper.casStatus(r.getId(), ReservationStatus.PENDING, ReservationStatus.USED) == 1;
    }

    private Reservation getOwned(Long userId, String reservationNo) {
        Reservation r = reservationMapper.selectOne(new LambdaQueryWrapper<Reservation>()
                .eq(Reservation::getReservationNo, reservationNo));
        // 别人的预约也返回“不存在”，不暴露单号是否有效
        if (r == null || !r.getUserId().equals(userId)) {
            throw new BizException(ErrorCode.NOT_FOUND, "预约不存在");
        }
        return r;
    }

    private static ReservationVO toVO(Reservation r, Charger c) {
        return new ReservationVO(r.getReservationNo(), c.getId(), c.getCode(), c.getStationId(),
                r.getStatus(), r.getExpireAt(), r.getCreatedAt());
    }
}
