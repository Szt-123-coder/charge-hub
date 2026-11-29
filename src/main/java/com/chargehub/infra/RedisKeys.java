package com.chargehub.infra;

/** Redis key 统一在这里定义，避免散落在代码里拼错 */
public final class RedisKeys {

    private RedisKeys() {
    }

    public static final String STATION_GEO = "station:geo";

    public static String stationDetail(Long stationId) {
        return "station:detail:" + stationId;
    }

    public static String chargerLock(Long chargerId) {
        return "lock:charger:" + chargerId;
    }

    public static String userLock(Long userId) {
        return "lock:user:" + userId;
    }

    public static String loginFail(String phone) {
        return "login:fail:" + phone;
    }

    public static String cancelCount(Long userId, String date) {
        return "reservation:cancel:" + userId + ":" + date;
    }

    public static String idempotent(Long userId, String key) {
        return "idem:" + userId + ":" + key;
    }

    public static String rateLimit(String name, String subject) {
        return "rl:" + name + ":" + subject;
    }
}
