package com.chargehub.reservation;

import com.chargehub.config.RabbitConfig;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.stereotype.Component;

/**
 * 消费到期的预约消息。重复投递没关系，expire 方法本身幂等。
 * 处理抛异常时按配置重试 3 次，仍失败则丢弃，由补偿任务兜底。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ReservationTimeoutListener {

    private final ReservationService reservationService;

    @RabbitListener(queues = RabbitConfig.TIMEOUT_QUEUE)
    public void onTimeout(ReservationMessage msg) {
        boolean expired = reservationService.expire(msg.reservationNo());
        log.debug("收到预约到期消息 reservationNo={} 是否取消={}", msg.reservationNo(), expired);
    }
}
