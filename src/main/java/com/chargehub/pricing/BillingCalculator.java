package com.chargehub.pricing;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * 分时电价计费。纯函数，不依赖 Spring，方便单元测试。
 *
 * <p>做法：把 [开始, 结束) 按电价时段切成若干段（可以跨多个时段、跨午夜、跨多天），
 * 假设充电功率恒定，总电量按每段时长占比分摊，每段分别算电费和服务费。
 *
 * <p>金额规则：
 * <ul>
 *   <li>全程用 BigDecimal，不用 double（0.1 + 0.2 != 0.3）</li>
 *   <li>电量保留 3 位小数，最后一段用“总量 - 前面各段之和”，保证各段电量相加正好等于总电量</li>
 *   <li>每段费用四舍五入到分，订单总额 = 各段费用之和，明细和总额对得上</li>
 * </ul>
 */
public final class BillingCalculator {

    private static final int KWH_SCALE = 3;
    private static final int MONEY_SCALE = 2;

    private BillingCalculator() {
    }

    public static BillingResult calculate(LocalDateTime start, LocalDateTime end, BigDecimal energyKwh,
                                          List<PeriodRule> rules) {
        if (!end.isAfter(start)) {
            throw new IllegalArgumentException("结束时间必须晚于开始时间");
        }
        if (energyKwh.signum() < 0) {
            throw new IllegalArgumentException("电量不能为负");
        }
        List<PeriodRule> sorted = validate(rules);
        List<Segment> segments = split(start, end, sorted);

        BigDecimal total = energyKwh.setScale(KWH_SCALE, RoundingMode.HALF_UP);
        long totalSeconds = Duration.between(start, end).getSeconds();
        BigDecimal allocated = BigDecimal.ZERO;
        BigDecimal elecSum = BigDecimal.ZERO;
        BigDecimal serviceSum = BigDecimal.ZERO;
        List<FeeItem> items = new ArrayList<>();
        for (int i = 0; i < segments.size(); i++) {
            Segment s = segments.get(i);
            BigDecimal kwh;
            if (i == segments.size() - 1) {
                kwh = total.subtract(allocated);
            } else {
                long sec = Duration.between(s.start, s.end).getSeconds();
                kwh = total.multiply(BigDecimal.valueOf(sec))
                        .divide(BigDecimal.valueOf(totalSeconds), KWH_SCALE, RoundingMode.HALF_UP);
            }
            allocated = allocated.add(kwh);
            BigDecimal elec = kwh.multiply(s.rule.electricityPrice()).setScale(MONEY_SCALE, RoundingMode.HALF_UP);
            BigDecimal service = kwh.multiply(s.rule.servicePrice()).setScale(MONEY_SCALE, RoundingMode.HALF_UP);
            elecSum = elecSum.add(elec);
            serviceSum = serviceSum.add(service);
            items.add(new FeeItem(s.rule.type(), s.start, s.end, kwh, s.rule.electricityPrice(),
                    s.rule.servicePrice(), elec, service));
        }
        return new BillingResult(total, elecSum, serviceSum, elecSum.add(serviceSum), items);
    }

    /** 按时段边界切分；相邻两段价格相同（例如 23:00-24:00 和次日 00:00-08:00 都是谷）则合并 */
    static List<Segment> split(LocalDateTime start, LocalDateTime end, List<PeriodRule> rules) {
        List<Segment> result = new ArrayList<>();
        LocalDateTime cursor = start;
        while (cursor.isBefore(end)) {
            LocalTime t = cursor.toLocalTime();
            PeriodRule rule = rules.stream().filter(r -> r.contains(t)).findFirst()
                    .orElseThrow(() -> new IllegalStateException("没有覆盖 " + t + " 的电价时段"));
            LocalDateTime periodEnd = rule.endTime().equals(LocalTime.MIDNIGHT)
                    ? cursor.toLocalDate().plusDays(1).atStartOfDay()
                    : cursor.toLocalDate().atTime(rule.endTime());
            LocalDateTime segEnd = periodEnd.isBefore(end) ? periodEnd : end;
            Segment last = result.isEmpty() ? null : result.get(result.size() - 1);
            if (last != null && samePrice(last.rule, rule) && last.end.equals(cursor)) {
                result.set(result.size() - 1, new Segment(last.start, segEnd, last.rule));
            } else {
                result.add(new Segment(cursor, segEnd, rule));
            }
            cursor = segEnd;
        }
        return result;
    }

    /** 时段必须从 00:00 开始、首尾相接、到 24:00 结束，不能有空档或重叠 */
    static List<PeriodRule> validate(List<PeriodRule> rules) {
        if (rules == null || rules.isEmpty()) {
            throw new IllegalStateException("电价方案没有配置时段");
        }
        List<PeriodRule> sorted = rules.stream().sorted(Comparator.comparing(PeriodRule::startTime)).toList();
        LocalTime expected = LocalTime.MIDNIGHT;
        for (int i = 0; i < sorted.size(); i++) {
            PeriodRule r = sorted.get(i);
            if (!r.startTime().equals(expected)) {
                throw new IllegalStateException("电价时段不连续，期望从 " + expected + " 开始，实际是 " + r.startTime());
            }
            boolean lastOne = i == sorted.size() - 1;
            if (r.endTime().equals(LocalTime.MIDNIGHT) != lastOne
                    || (!lastOne && !r.endTime().isAfter(r.startTime()))) {
                throw new IllegalStateException("电价时段配置错误: " + r);
            }
            expected = r.endTime();
        }
        return sorted;
    }

    private static boolean samePrice(PeriodRule a, PeriodRule b) {
        return a.type().equals(b.type())
                && a.electricityPrice().compareTo(b.electricityPrice()) == 0
                && a.servicePrice().compareTo(b.servicePrice()) == 0;
    }

    record Segment(LocalDateTime start, LocalDateTime end, PeriodRule rule) {
    }
}
