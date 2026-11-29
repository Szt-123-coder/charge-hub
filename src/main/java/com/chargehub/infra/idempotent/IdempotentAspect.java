package com.chargehub.infra.idempotent;

import com.chargehub.common.BizException;
import com.chargehub.common.ErrorCode;
import com.chargehub.infra.RedisKeys;
import com.chargehub.security.SecurityUtils;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.time.Duration;

/**
 * SET NX 抢占 key：抢到的执行业务，没抢到的直接返回“重复提交”。
 * 业务失败时删除 key，允许用户修正后重试；成功则保留到过期，期间重复请求都被挡掉。
 * 这是第一道防线，数据库的状态条件更新和唯一索引是最后一道防线。
 */
@Aspect
@Component
@RequiredArgsConstructor
public class IdempotentAspect {

    public static final String HEADER = "Idempotency-Key";

    private final StringRedisTemplate redis;

    @Around("@annotation(idempotent)")
    public Object around(ProceedingJoinPoint pjp, Idempotent idempotent) throws Throwable {
        HttpServletRequest request = ((ServletRequestAttributes) RequestContextHolder.currentRequestAttributes())
                .getRequest();
        String key = request.getHeader(HEADER);
        if (!StringUtils.hasText(key) || key.length() > 64) {
            throw new BizException(ErrorCode.BAD_REQUEST, "缺少请求头 " + HEADER);
        }
        String redisKey = RedisKeys.idempotent(SecurityUtils.currentUserId(), key);
        Boolean first = redis.opsForValue()
                .setIfAbsent(redisKey, "1", Duration.ofSeconds(idempotent.ttlSeconds()));
        if (!Boolean.TRUE.equals(first)) {
            throw new BizException(ErrorCode.DUPLICATE_REQUEST);
        }
        try {
            return pjp.proceed();
        } catch (Throwable t) {
            redis.delete(redisKey);
            throw t;
        }
    }
}
