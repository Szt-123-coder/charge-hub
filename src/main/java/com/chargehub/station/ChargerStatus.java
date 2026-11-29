package com.chargehub.station;

/**
 * 充电桩状态。合法的流转：
 * <pre>
 * IDLE → RESERVED（预约）  → IDLE（取消/超时）
 *      ↘ CHARGING（开始充电，预约过的从 RESERVED 进入） → IDLE（结束充电）
 * IDLE → FAULT（报修） → IDLE（修复）
 * </pre>
 * 所有流转都通过 ChargerMapper.casStatus 做“带旧状态条件”的更新。
 */
public enum ChargerStatus {
    IDLE, RESERVED, CHARGING, FAULT
}
