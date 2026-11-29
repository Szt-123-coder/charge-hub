package com.chargehub.station;

import com.chargehub.infra.RedisKeys;
import com.chargehub.station.StationDtos.StationDetailVO;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.Duration;
import java.util.Optional;
import java.util.concurrent.ThreadLocalRandom;

/**
 * 站点详情缓存（Cache-Aside）。
 * <ul>
 *   <li>读：先查缓存，未命中查库再回填</li>
 *   <li>写：先改库，<b>事务提交后</b>再删缓存。如果在事务里就删，提交前另一个请求读到旧数据又回填，缓存就脏了</li>
 *   <li>穿透：不存在的站点也缓存一个空标记，TTL 短一些</li>
 *   <li>雪崩：TTL 加随机抖动，避免大量 key 同时过期</li>
 * </ul>
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class StationCache {

    static final String NULL_MARK = "NULL";
    private static final Duration TTL = Duration.ofMinutes(5);
    private static final Duration NULL_TTL = Duration.ofSeconds(60);

    private final StringRedisTemplate redis;
    private final ObjectMapper om;

    /** 返回 null 表示没缓存；返回 Optional.empty() 表示缓存了“不存在” */
    public Optional<StationDetailVO> get(Long stationId) {
        String json = redis.opsForValue().get(RedisKeys.stationDetail(stationId));
        if (json == null) {
            return null;
        }
        if (NULL_MARK.equals(json)) {
            return Optional.empty();
        }
        try {
            return Optional.of(om.readValue(json, StationDetailVO.class));
        } catch (JsonProcessingException e) {
            log.warn("站点缓存反序列化失败，删除后回源 stationId={}", stationId, e);
            redis.delete(RedisKeys.stationDetail(stationId));
            return null;
        }
    }

    public void put(Long stationId, StationDetailVO vo) {
        String key = RedisKeys.stationDetail(stationId);
        if (vo == null) {
            redis.opsForValue().set(key, NULL_MARK, NULL_TTL);
            return;
        }
        try {
            long jitter = ThreadLocalRandom.current().nextLong(0, 60);
            redis.opsForValue().set(key, om.writeValueAsString(vo), TTL.plusSeconds(jitter));
        } catch (JsonProcessingException e) {
            log.warn("站点缓存序列化失败 stationId={}", stationId, e);
        }
    }

    public void evictAfterCommit(Long stationId) {
        Runnable evict = () -> redis.delete(RedisKeys.stationDetail(stationId));
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    evict.run();
                }
            });
        } else {
            evict.run();
        }
    }
}
