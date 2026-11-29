package com.chargehub.order;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;

class MeterSimulatorTest {

    private static final LocalDateTime START = LocalDateTime.of(2026, 11, 20, 10, 0);

    @Test
    void energyIsPowerTimesHoursTimesEfficiency() {
        // 7kW × 2h × 0.9 = 12.6 kWh
        assertThat(MeterSimulator.energy(new BigDecimal("7.0"), START, START.plusHours(2)))
                .isEqualByComparingTo("12.600");
    }

    @Test
    void cappedByBatteryCapacity() {
        // 120kW 充 2 小时理论 216 kWh，但电池最多 75 kWh
        assertThat(MeterSimulator.energy(new BigDecimal("120.0"), START, START.plusHours(2)))
                .isEqualByComparingTo("75.000");
    }
}
