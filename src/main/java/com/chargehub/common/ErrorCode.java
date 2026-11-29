package com.chargehub.common;

import lombok.Getter;
import org.springframework.http.HttpStatus;

/**
 * 错误码按模块分段：1xxxx 通用，2xxxx 用户与钱包，3xxxx 站点与桩，4xxxx 预约，5xxxx 订单。
 */
@Getter
public enum ErrorCode {
    BAD_REQUEST(10001, HttpStatus.BAD_REQUEST, "参数错误"),
    UNAUTHORIZED(10002, HttpStatus.UNAUTHORIZED, "未登录或登录已过期"),
    FORBIDDEN(10003, HttpStatus.FORBIDDEN, "没有权限"),
    NOT_FOUND(10004, HttpStatus.NOT_FOUND, "资源不存在"),
    TOO_MANY_REQUESTS(10005, HttpStatus.TOO_MANY_REQUESTS, "操作太频繁，请稍后再试"),
    DUPLICATE_REQUEST(10006, HttpStatus.CONFLICT, "请求正在处理或已处理，请勿重复提交"),
    SYSTEM_BUSY(10007, HttpStatus.SERVICE_UNAVAILABLE, "系统繁忙，请稍后再试"),
    INTERNAL_ERROR(10500, HttpStatus.INTERNAL_SERVER_ERROR, "服务器内部错误"),

    PHONE_EXISTS(20001, HttpStatus.CONFLICT, "手机号已注册"),
    BAD_CREDENTIALS(20002, HttpStatus.UNAUTHORIZED, "手机号或密码错误"),
    LOGIN_LOCKED(20003, HttpStatus.TOO_MANY_REQUESTS, "密码错误次数过多，请 15 分钟后再试"),
    INSUFFICIENT_BALANCE(20004, HttpStatus.CONFLICT, "余额不足，请先充值"),
    BAD_SIGNATURE(20005, HttpStatus.BAD_REQUEST, "签名校验失败"),

    STATION_CLOSED(30001, HttpStatus.CONFLICT, "充电站已停业"),
    CHARGER_UNAVAILABLE(30002, HttpStatus.CONFLICT, "充电桩当前不可用"),
    CHARGER_BUSY(30003, HttpStatus.CONFLICT, "充电桩正被其他用户操作，请稍后再试"),

    HAS_ACTIVE_RESERVATION(40001, HttpStatus.CONFLICT, "你已有一个进行中的预约"),
    RESERVATION_NOT_PENDING(40002, HttpStatus.CONFLICT, "预约已失效"),
    TOO_MANY_CANCELS(40003, HttpStatus.CONFLICT, "今天取消预约次数已达上限，明天再来"),

    HAS_ACTIVE_ORDER(50001, HttpStatus.CONFLICT, "你有正在充电或未支付的订单"),
    ORDER_STATUS_INVALID(50002, HttpStatus.CONFLICT, "订单状态不允许此操作");

    private final int code;
    private final HttpStatus httpStatus;
    private final String message;

    ErrorCode(int code, HttpStatus httpStatus, String message) {
        this.code = code;
        this.httpStatus = httpStatus;
        this.message = message;
    }
}
