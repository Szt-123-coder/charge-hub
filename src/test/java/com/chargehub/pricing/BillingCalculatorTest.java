package com.chargehub.pricing;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class BillingCalculatorTest {

    /** 和 sql/02_seed.sql 里的“标准分时电价”一致 */
    static final List<PeriodRule> STANDARD = List.of(
            rule("VALLEY", "00:00", "08:00", "0.30", "0.40"),
            rule("FLAT", "08:00", "10:00", "0.65", "0.60"),
            rule("PEAK", "10:00", "12:00", "1.05", "0.80"),
            rule("FLAT", "12:00", "14:00", "0.65", "0.60"),
            rule("PEAK", "14:00", "19:00", "1.05", "0.80"),
            rule("SHARP", "19:00", "21:00", "1.25", "0.80"),
            rule("FLAT", "21:00", "23:00", "0.65", "0.60"),
            rule("VALLEY", "23:00", "00:00", "0.30", "0.40"));

    static PeriodRule rule(String type, String s, String e, String elec, String service) {
        return new PeriodRule(type, LocalTime.parse(s), LocalTime.parse(e), new BigDecimal(elec), new BigDecimal(service));
    }

    static LocalDateTime t(String s) {
        return LocalDateTime.parse("2026-11-20T" + s);
    }

    @Test
    @DisplayName("全程在一个时段内：电量 × (电价 + 服务费)")
    void singlePeriod() {
        BillingResult r = BillingCalculator.calculate(t("02:00"), t("03:00"), new BigDecimal("10"), STANDARD);
        assertThat(r.items()).hasSize(1);
        assertThat(r.electricityFee()).isEqualByComparingTo("3.00");
        assertThat(r.serviceFee()).isEqualByComparingTo("4.00");
        assertThat(r.totalAmount()).isEqualByComparingTo("7.00");
    }

    @Test
    @DisplayName("跨平段和峰段：电量按时长比例分摊")
    void crossTwoPeriods() {
        // 09:30-10:30，前 30 分钟平段，后 30 分钟峰段，各 5 kWh
        BillingResult r = BillingCalculator.calculate(t("09:30"), t("10:30"), new BigDecimal("10"), STANDARD);
        assertThat(r.items()).extracting(FeeItem::periodType).containsExactly("FLAT", "PEAK");
        assertThat(r.items().get(0).energyKwh()).isEqualByComparingTo("5.000");
        assertThat(r.items().get(1).energyKwh()).isEqualByComparingTo("5.000");
        // 5 × (0.65 + 0.60) + 5 × (1.05 + 0.80) = 6.25 + 9.25
        assertThat(r.totalAmount()).isEqualByComparingTo("15.50");
    }

    @Test
    @DisplayName("跨午夜：23 点的谷段和次日 0 点的谷段价格相同，合并成一段")
    void crossMidnightMerged() {
        BillingResult r = BillingCalculator.calculate(t("22:30"), t("23:59").plusMinutes(91), new BigDecimal("30"),
                STANDARD);
        // 22:30-23:00 平段，23:00-次日 01:30 谷段
        assertThat(r.items()).extracting(FeeItem::periodType).containsExactly("FLAT", "VALLEY");
        assertThat(r.items().get(1).start()).isEqualTo(t("23:00"));
        assertThat(r.items().get(1).end()).isEqualTo(LocalDateTime.parse("2026-11-21T01:30"));
    }

    @Test
    @DisplayName("跨多天的长时间充电也能正确切分")
    void multipleDays() {
        BillingResult r = BillingCalculator.calculate(t("08:00"), t("08:00").plusDays(2), new BigDecimal("48"),
                STANDARD);
        BigDecimal kwh = r.items().stream().map(FeeItem::energyKwh).reduce(BigDecimal.ZERO, BigDecimal::add);
        assertThat(kwh).isEqualByComparingTo("48.000");
        // 首段从开始时间算起，末段到结束时间为止，中间没有遗漏
        assertThat(r.items().get(0).start()).isEqualTo(t("08:00"));
        assertThat(r.items().get(r.items().size() - 1).end()).isEqualTo(t("08:00").plusDays(2));
    }

    @Test
    @DisplayName("除不尽时：各段电量之和等于总电量，各段费用之和等于总额")
    void roundingIsConsistent() {
        // 3 个时段时长 1:1:1，10 kWh 除不尽
        BillingResult r = BillingCalculator.calculate(t("09:00"), t("12:00").plusHours(1), new BigDecimal("10"),
                STANDARD);
        BigDecimal kwh = r.items().stream().map(FeeItem::energyKwh).reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal fee = r.items().stream().map(i -> i.electricityFee().add(i.serviceFee()))
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        assertThat(kwh).isEqualByComparingTo("10.000");
        assertThat(fee).isEqualByComparingTo(r.totalAmount());
        assertThat(r.totalAmount().scale()).isEqualTo(2);
    }

    @Test
    @DisplayName("电量为 0（插枪后没充进电）费用为 0")
    void zeroEnergy() {
        BillingResult r = BillingCalculator.calculate(t("10:00"), t("10:05"), BigDecimal.ZERO, STANDARD);
        assertThat(r.totalAmount()).isEqualByComparingTo("0");
    }

    @Test
    @DisplayName("结束时间不晚于开始时间时拒绝计费")
    void invalidRange() {
        assertThatThrownBy(() -> BillingCalculator.calculate(t("10:00"), t("10:00"), BigDecimal.ONE, STANDARD))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("电价时段有空档时拒绝使用")
    void gapInPeriods() {
        List<PeriodRule> gap = List.of(
                rule("VALLEY", "00:00", "08:00", "0.3", "0.4"),
                rule("PEAK", "09:00", "00:00", "1.0", "0.8"));
        assertThatThrownBy(() -> BillingCalculator.validate(gap)).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("不连续");
    }

    @Test
    @DisplayName("电价时段没有覆盖到 24 点时拒绝使用")
    void notCoveringWholeDay() {
        List<PeriodRule> partial = List.of(rule("VALLEY", "00:00", "08:00", "0.3", "0.4"));
        assertThatThrownBy(() -> BillingCalculator.validate(partial)).isInstanceOf(IllegalStateException.class);
    }
}
