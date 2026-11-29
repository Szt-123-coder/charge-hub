package com.chargehub.infra.oplog;

import com.chargehub.security.SecurityUtils;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.springframework.stereotype.Component;

import java.util.Arrays;

/**
 * 记录管理端操作日志。写日志失败只打印告警，不能影响业务本身。
 * 日志量大时可以改成发 MQ 异步落库。
 */
@Slf4j
@Aspect
@Component
@RequiredArgsConstructor
public class OpLogAspect {

    private final OpLogMapper mapper;

    @Around("@annotation(opLog)")
    public Object around(ProceedingJoinPoint pjp, OpLog opLog) throws Throwable {
        long start = System.currentTimeMillis();
        Throwable error = null;
        try {
            return pjp.proceed();
        } catch (Throwable t) {
            error = t;
            throw t;
        } finally {
            try {
                OpLogRecord r = new OpLogRecord();
                r.setUserId(SecurityUtils.currentUserIdOrNull());
                r.setAction(opLog.value());
                r.setTarget(truncate(Arrays.toString(pjp.getArgs()), 100));
                r.setSuccess(error == null);
                r.setCostMs((int) (System.currentTimeMillis() - start));
                r.setErrorMsg(error == null ? null : truncate(error.getMessage(), 255));
                mapper.insert(r);
            } catch (Exception e) {
                log.warn("写操作日志失败", e);
            }
        }
    }

    private static String truncate(String s, int max) {
        return s == null || s.length() <= max ? s : s.substring(0, max);
    }
}
