package com.chargehub.station;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.chargehub.common.BizException;
import com.chargehub.common.ErrorCode;
import com.chargehub.infra.RedisKeys;
import com.chargehub.pricing.PricingService;
import com.chargehub.station.StationDtos.ChargerVO;
import com.chargehub.station.StationDtos.CreateChargerRequest;
import com.chargehub.station.StationDtos.CreateStationRequest;
import com.chargehub.station.StationDtos.NearbyStationVO;
import com.chargehub.station.StationDtos.PriceVO;
import com.chargehub.station.StationDtos.StationDetailVO;
import com.chargehub.station.StationMapper.ChargerCountRow;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.geo.Distance;
import org.springframework.data.geo.GeoResult;
import org.springframework.data.geo.GeoResults;
import org.springframework.data.geo.Metrics;
import org.springframework.data.geo.Point;
import org.springframework.data.redis.connection.RedisGeoCommands.GeoLocation;
import org.springframework.data.redis.connection.RedisGeoCommands.GeoSearchCommandArgs;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.domain.geo.GeoReference;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;

@Slf4j
@Service
@RequiredArgsConstructor
public class StationService {

    private final StationMapper stationMapper;
    private final ChargerMapper chargerMapper;
    private final PricingService pricingService;
    private final StationCache cache;
    private final StringRedisTemplate redis;

    /** 启动时用数据库重建 GEO 索引，Redis 数据丢了也能自愈 */
    @EventListener(ApplicationReadyEvent.class)
    public void rebuildGeoIndex() {
        List<Station> open = stationMapper.selectList(new LambdaQueryWrapper<Station>().eq(Station::getStatus, 1));
        redis.delete(RedisKeys.STATION_GEO);
        if (!open.isEmpty()) {
            List<GeoLocation<String>> locations = open.stream()
                    .map(s -> new GeoLocation<>(String.valueOf(s.getId()),
                            new Point(s.getLongitude().doubleValue(), s.getLatitude().doubleValue())))
                    .toList();
            redis.opsForGeo().add(RedisKeys.STATION_GEO, locations);
        }
        log.info("GEO 索引重建完成，共 {} 个营业站点", open.size());
    }

    /**
     * 附近的站：Redis GEOSEARCH 按距离取 id，再批量查站点和各状态桩数。
     * MySQL 做距离排序要对每行算球面距离、无法走普通索引，所以放到 Redis。
     */
    public List<NearbyStationVO> nearby(double lng, double lat, double radiusKm, int limit) {
        GeoResults<GeoLocation<String>> results = redis.opsForGeo().search(RedisKeys.STATION_GEO,
                GeoReference.fromCoordinate(lng, lat), new Distance(radiusKm, Metrics.KILOMETERS),
                GeoSearchCommandArgs.newGeoSearchArgs().includeDistance().sortAscending().limit(limit));
        if (results == null || results.getContent().isEmpty()) {
            return List.of();
        }
        Map<Long, Double> distance = new LinkedHashMap<>();
        for (GeoResult<GeoLocation<String>> r : results.getContent()) {
            distance.put(Long.valueOf(r.getContent().getName()), r.getDistance().getValue());
        }
        Map<Long, Station> stations = stationMapper.selectBatchIds(distance.keySet()).stream()
                .collect(Collectors.toMap(Station::getId, Function.identity()));
        Map<Long, List<ChargerCountRow>> counts = stationMapper.countChargers(distance.keySet()).stream()
                .collect(Collectors.groupingBy(ChargerCountRow::stationId));

        List<NearbyStationVO> list = new ArrayList<>();
        distance.forEach((id, km) -> {
            Station s = stations.get(id);
            if (s == null || s.getStatus() != 1) {
                return; // GEO 索引和数据库短暂不一致时跳过
            }
            List<ChargerCountRow> rows = counts.getOrDefault(id, List.of());
            list.add(new NearbyStationVO(id, s.getName(), s.getAddress(), Math.round(km * 100) / 100.0,
                    sum(rows, "DC", true), sum(rows, "DC", false),
                    sum(rows, "AC", true), sum(rows, "AC", false)));
        });
        return list;
    }

    private static long sum(List<ChargerCountRow> rows, String type, boolean idleOnly) {
        return rows.stream()
                .filter(r -> r.type().equals(type))
                .filter(r -> !idleOnly || ChargerStatus.IDLE.name().equals(r.status()))
                .mapToLong(ChargerCountRow::cnt).sum();
    }

    public StationDetailVO detail(Long stationId) {
        Optional<StationDetailVO> cached = cache.get(stationId);
        if (cached != null) {
            return cached.orElseThrow(() -> new BizException(ErrorCode.NOT_FOUND, "充电站不存在"));
        }
        Station s = stationMapper.selectById(stationId);
        if (s == null) {
            cache.put(stationId, null);
            throw new BizException(ErrorCode.NOT_FOUND, "充电站不存在");
        }
        List<PriceVO> prices = pricingService.rules(s.getPricePlanId()).stream()
                .map(r -> new PriceVO(r.type(), r.startTime(), r.endTime(), r.electricityPrice(), r.servicePrice()))
                .toList();
        List<ChargerVO> chargers = chargerMapper.selectList(new LambdaQueryWrapper<Charger>()
                        .eq(Charger::getStationId, stationId).orderByAsc(Charger::getCode))
                .stream().map(ChargerVO::of).toList();
        StationDetailVO vo = new StationDetailVO(s.getId(), s.getName(), s.getCity(), s.getAddress(),
                s.getLongitude(), s.getLatitude(), s.getStatus() == 1, prices, chargers);
        cache.put(stationId, vo);
        return vo;
    }

    public Station getStation(Long id) {
        Station s = stationMapper.selectById(id);
        if (s == null) {
            throw new BizException(ErrorCode.NOT_FOUND, "充电站不存在");
        }
        return s;
    }

    public Charger getCharger(Long id) {
        Charger c = chargerMapper.selectById(id);
        if (c == null) {
            throw new BizException(ErrorCode.NOT_FOUND, "充电桩不存在");
        }
        return c;
    }

    /**
     * 改桩状态，失败返回 false。调用方必须在事务里调用，缓存会在事务提交后失效。
     */
    public boolean changeChargerStatus(Charger charger, ChargerStatus from, ChargerStatus to) {
        boolean ok = chargerMapper.casStatus(charger.getId(), from, to) == 1;
        if (ok) {
            cache.evictAfterCommit(charger.getStationId());
        }
        return ok;
    }

    // ---------------- 管理端 ----------------

    @Transactional(rollbackFor = Exception.class)
    public Long createStation(CreateStationRequest req) {
        pricingService.rules(req.pricePlanId()); // 校验电价方案存在且时段完整
        Station s = new Station();
        s.setName(req.name());
        s.setCity(req.city());
        s.setAddress(req.address());
        s.setLongitude(req.longitude());
        s.setLatitude(req.latitude());
        s.setPricePlanId(req.pricePlanId());
        s.setStatus(1);
        stationMapper.insert(s);
        if (req.chargers() != null) {
            req.chargers().forEach(c -> insertCharger(s.getId(), c));
        }
        afterCommit(() -> redis.opsForGeo().add(RedisKeys.STATION_GEO,
                new Point(s.getLongitude().doubleValue(), s.getLatitude().doubleValue()), String.valueOf(s.getId())));
        return s.getId();
    }

    @Transactional(rollbackFor = Exception.class)
    public Long addCharger(Long stationId, CreateChargerRequest req) {
        getStation(stationId);
        Long id = insertCharger(stationId, req);
        cache.evictAfterCommit(stationId);
        return id;
    }

    private Long insertCharger(Long stationId, CreateChargerRequest req) {
        Charger c = new Charger();
        c.setStationId(stationId);
        c.setCode(req.code());
        c.setType(req.type());
        c.setPowerKw(req.powerKw());
        c.setStatus(ChargerStatus.IDLE.name());
        c.setVersion(0);
        try {
            chargerMapper.insert(c);
        } catch (DuplicateKeyException e) {
            throw new BizException(ErrorCode.BAD_REQUEST, "桩编号已存在: " + req.code());
        }
        return c.getId();
    }

    /** 报修：只有空闲的桩能直接标记故障；正在充电的要等结束 */
    @Transactional(rollbackFor = Exception.class)
    public void markFault(Long chargerId) {
        Charger c = getCharger(chargerId);
        if (!changeChargerStatus(c, ChargerStatus.IDLE, ChargerStatus.FAULT)) {
            throw new BizException(ErrorCode.CHARGER_UNAVAILABLE, "只有空闲的桩可以标记故障，当前状态 " + c.getStatus());
        }
    }

    @Transactional(rollbackFor = Exception.class)
    public void recover(Long chargerId) {
        Charger c = getCharger(chargerId);
        if (!changeChargerStatus(c, ChargerStatus.FAULT, ChargerStatus.IDLE)) {
            throw new BizException(ErrorCode.CHARGER_UNAVAILABLE, "只有故障的桩可以恢复，当前状态 " + c.getStatus());
        }
    }

    @Transactional(rollbackFor = Exception.class)
    public void setStationOpen(Long stationId, boolean open) {
        Station s = getStation(stationId);
        s.setStatus(open ? 1 : 0);
        stationMapper.updateById(s);
        cache.evictAfterCommit(stationId);
        afterCommit(() -> {
            if (open) {
                redis.opsForGeo().add(RedisKeys.STATION_GEO,
                        new Point(s.getLongitude().doubleValue(), s.getLatitude().doubleValue()), String.valueOf(s.getId()));
            } else {
                redis.opsForGeo().remove(RedisKeys.STATION_GEO, String.valueOf(s.getId()));
            }
        });
    }

    public List<Station> listStations() {
        return stationMapper.selectList(new LambdaQueryWrapper<Station>().orderByAsc(Station::getId));
    }

    private static void afterCommit(Runnable r) {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    r.run();
                }
            });
        } else {
            r.run();
        }
    }
}
