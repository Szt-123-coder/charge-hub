package com.chargehub.infra;

import com.chargehub.common.BizException;
import com.chargehub.common.ErrorCode;
import lombok.RequiredArgsConstructor;
import org.redisson.api.RLock;
import org.redisson.api.RedissonClient;
import org.springframework.stereotype.Component;

import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

/**
 * 充电桩维度的分布式锁（Redisson）。
 * <ul>
 *   <li>不指定 leaseTime，Redisson 的看门狗每 10 秒续期一次，业务没执行完锁不会提前过期</li>
 *   <li>等待 500ms 拿不到就失败，告诉用户“桩正在被操作”，不让请求在这里堆积</li>
 *   <li>Redisson 解锁会校验持有者，不会误删别人的锁（自己用 SET NX 实现时要用 Lua 比较再删除）</li>
 * </ul>
 */
@Component
@RequiredArgsConstructor
public class ChargerLock {

    private static final long WAIT_MS = 500;

    private final RedissonClient redisson;

    public <T> T runLocked(Long chargerId, Supplier<T> action) {
        RLock lock = redisson.getLock(RedisKeys.chargerLock(chargerId));
        boolean locked;
        try {
            locked = lock.tryLock(WAIT_MS, TimeUnit.MILLISECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new BizException(ErrorCode.SYSTEM_BUSY);
        }
        if (!locked) {
            throw new BizException(ErrorCode.CHARGER_BUSY);
        }
        try {
            return action.get();
        } finally {
            if (lock.isHeldByCurrentThread()) {
                lock.unlock();
            }
        }
    }
}
