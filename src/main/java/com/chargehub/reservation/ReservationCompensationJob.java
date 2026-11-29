package com.chargehub.reservation;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 兜底：每分钟扫一次已经过期超过 30 秒、但还是 PENDING 的预约（消息丢失、发送失败、消费失败等情况）。
 * 多实例部署时多个实例会同时扫，但 expire 是 CAS 更新，重复执行没有副作用；
 * 量大时可以加分布式锁或换成 XXL-JOB 这类调度框架，只让一个实例执行。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ReservationCompensationJob {

    private static final int BATCH = 200;

    private final ReservationMapper reservationMapper;
    private final ReservationService reservationService;

    @Scheduled(fixedDelayString = "${app.reservation.compensation-interval:60000}", initialDelay = 30000)
    public void scan() {
        List<Reservation> overdue = reservationMapper.findOverdue(LocalDateTime.now().minusSeconds(30), BATCH);
        int fixed = 0;
        for (Reservation r : overdue) {
            try {
                if (reservationService.expire(r.getReservationNo())) {
                    fixed++;
                }
            } catch (Exception e) {
                log.error("补偿取消预约失败 reservationNo={}", r.getReservationNo(), e);
            }
        }
        if (fixed > 0) {
            log.warn("补偿任务取消了 {} 个超时预约（说明延迟消息有遗漏）", fixed);
        }
    }
}
