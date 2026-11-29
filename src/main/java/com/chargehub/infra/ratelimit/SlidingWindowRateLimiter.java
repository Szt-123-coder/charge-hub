package com.chargehub.infra.ratelimit;

import lombok.RequiredArgsConstructor;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.UUID;

/**
 * 滑动窗口限流：ZSET 里存每次请求的时间戳。
 * 先删掉窗口之外的旧记录，再数窗口内的数量，没超限就记一笔。三步放在一个 Lua 脚本里，保证原子性。
 * 相比固定窗口（INCR + EXPIRE），不会出现“窗口交界处瞬间放过 2 倍流量”的问题。
 */
@Component
@RequiredArgsConstructor
public class SlidingWindowRateLimiter {

    private static final DefaultRedisScript<Long> SCRIPT = new DefaultRedisScript<>("""
            local key = KEYS[1]
            local now = tonumber(ARGV[1])
            local window = tonumber(ARGV[2])
            local limit = tonumber(ARGV[3])
            redis.call('ZREMRANGEBYSCORE', key, 0, now - window)
            if redis.call('ZCARD', key) >= limit then
              return 0
            end
            redis.call('ZADD', key, now, ARGV[4])
            redis.call('PEXPIRE', key, window)
            return 1
            """, Long.class);

    private final StringRedisTemplate redis;

    public boolean tryAcquire(String key, int permits, int windowSeconds) {
        long now = System.currentTimeMillis();
        Long ok = redis.execute(SCRIPT, List.of(key), String.valueOf(now),
                String.valueOf(windowSeconds * 1000L), String.valueOf(permits), now + "-" + UUID.randomUUID());
        return ok != null && ok == 1L;
    }
}
