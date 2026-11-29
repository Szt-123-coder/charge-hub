package com.chargehub.common;

import org.slf4j.MDC;

/**
 * 统一返回体。code = 0 表示成功；traceId 方便用户反馈问题时定位日志。
 */
public record Result<T>(int code, String message, T data, String traceId) {

    public static <T> Result<T> ok(T data) {
        return new Result<>(0, "ok", data, MDC.get(TraceIdFilter.MDC_KEY));
    }

    public static Result<Void> ok() {
        return ok(null);
    }

    public static <T> Result<T> fail(ErrorCode code, String message) {
        return new Result<>(code.getCode(), message, null, MDC.get(TraceIdFilter.MDC_KEY));
    }
}
