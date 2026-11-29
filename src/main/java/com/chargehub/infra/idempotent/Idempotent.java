package com.chargehub.infra.idempotent;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * 接口幂等：客户端在请求头 Idempotency-Key 里带一个唯一值（如 UUID），同一个值只会被处理一次。
 * 用于“开始充电”“支付”这类重复提交会产生副作用的接口。
 */
@Target(ElementType.METHOD)
@Retention(RetentionPolicy.RUNTIME)
public @interface Idempotent {

    /** key 的保留时长（秒） */
    long ttlSeconds() default 86400;
}
