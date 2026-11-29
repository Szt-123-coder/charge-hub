package com.chargehub.pricing;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 电价方案很少变、读得很频繁，用本地缓存。
 * 多实例部署时，改价后其他实例的本地缓存不会自动失效，可以通过 Redis Pub/Sub 广播失效消息，
 * 或者让新方案在“下一个整点”才生效，给各实例留出刷新时间。
 */
@Service
@RequiredArgsConstructor
public class PricingService {

    private final PricePeriodMapper periodMapper;
    private final Map<Long, List<PeriodRule>> cache = new ConcurrentHashMap<>();

    public List<PeriodRule> rules(Long planId) {
        return cache.computeIfAbsent(planId, id -> {
            List<PeriodRule> rules = periodMapper.selectList(new LambdaQueryWrapper<PricePeriod>()
                    .eq(PricePeriod::getPlanId, id).orderByAsc(PricePeriod::getStartTime))
                    .stream().map(PeriodRule::of).toList();
            return BillingCalculator.validate(rules);
        });
    }

    public BillingResult bill(Long planId, LocalDateTime start, LocalDateTime end, BigDecimal energyKwh) {
        return BillingCalculator.calculate(start, end, energyKwh, rules(planId));
    }

    public void evict(Long planId) {
        cache.remove(planId);
    }
}
