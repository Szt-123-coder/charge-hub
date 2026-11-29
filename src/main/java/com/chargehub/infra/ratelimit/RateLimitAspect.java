package com.chargehub.infra.ratelimit;

import com.chargehub.common.BizException;
import com.chargehub.common.ErrorCode;
import com.chargehub.infra.RedisKeys;
import com.chargehub.security.SecurityUtils;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.aspectj.lang.annotation.Aspect;
import org.aspectj.lang.annotation.Before;
import org.springframework.stereotype.Component;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

@Aspect
@Component
@RequiredArgsConstructor
public class RateLimitAspect {

    private final SlidingWindowRateLimiter limiter;

    @Before("@annotation(rateLimit)")
    public void before(RateLimit rateLimit) {
        Long userId = SecurityUtils.currentUserIdOrNull();
        String subject;
        if (userId != null) {
            subject = "u" + userId;
        } else {
            HttpServletRequest req = ((ServletRequestAttributes) RequestContextHolder.currentRequestAttributes())
                    .getRequest();
            subject = "ip" + req.getRemoteAddr();
        }
        String key = RedisKeys.rateLimit(rateLimit.name(), subject);
        if (!limiter.tryAcquire(key, rateLimit.permits(), rateLimit.windowSeconds())) {
            throw new BizException(ErrorCode.TOO_MANY_REQUESTS);
        }
    }
}
