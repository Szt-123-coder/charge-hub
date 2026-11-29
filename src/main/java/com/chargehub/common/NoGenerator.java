package com.chargehub.common;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.concurrent.ThreadLocalRandom;

/**
 * 业务单号：前缀 + 时间到毫秒 + 6 位随机数，例如 CO20261129153012123456789。
 * 单机够用；多实例高并发下应换成雪花算法或 Redis INCR，面试时可以展开。
 */
public final class NoGenerator {

    private static final DateTimeFormatter FMT = DateTimeFormatter.ofPattern("yyyyMMddHHmmssSSS");

    private NoGenerator() {
    }

    public static String next(String prefix) {
        return prefix + LocalDateTime.now().format(FMT)
                + String.format("%06d", ThreadLocalRandom.current().nextInt(1_000_000));
    }
}
