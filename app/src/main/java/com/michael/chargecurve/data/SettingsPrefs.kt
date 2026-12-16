package com.michael.chargecurve.data

import android.content.Context

/** 采样频率等设置（SharedPreferences） */
object SettingsPrefs {
    const val PREFS_NAME = "settings"
    private const val KEY_SCREEN_ON = "interval_screen_on"
    private const val KEY_SCREEN_OFF = "interval_screen_off"
    private const val KEY_DESIGN_CAPACITY = "design_capacity_mah"
    private const val KEY_DUAL_CELL = "dual_cell"
    private const val KEY_LOCK_DISPLAY_TRIGGER = "lock_display_trigger"
    private const val KEY_LOCK_DISPLAY_ITEMS = "lock_display_items"
    private const val KEY_LOCK_DISPLAY_DIM_AFTER = "lock_display_dim_after"

    const val DEFAULT_SCREEN_ON_MS = 1000L
    const val DEFAULT_SCREEN_OFF_MS = 5000L

    /** 锁屏显示触发方式：关闭 / 息屏时自动 / 仅充电时 */
    const val LOCK_DISPLAY_TRIGGER_OFF = 0
    const val LOCK_DISPLAY_TRIGGER_SCREEN_OFF = 1
    const val LOCK_DISPLAY_TRIGGER_CHARGING = 2

    const val LOCK_DISPLAY_ITEM_TIME = "time"
    const val LOCK_DISPLAY_ITEM_DATE = "date"
    const val LOCK_DISPLAY_ITEM_STATUS = "status"
    const val LOCK_DISPLAY_ITEM_BATTERY = "battery"
    const val LOCK_DISPLAY_ITEM_POWER = "power"
    const val LOCK_DISPLAY_ITEM_CURRENT = "current"
    const val LOCK_DISPLAY_ITEM_VOLTAGE = "voltage"
    const val LOCK_DISPLAY_ITEM_TEMP = "temp"
    const val LOCK_DISPLAY_ITEM_HEALTH = "health"
    const val LOCK_DISPLAY_ITEM_CAPACITY = "capacity"
    const val LOCK_DISPLAY_ITEM_SESSION = "session"

    /** 锁屏显示项及顺序（设置页与锁屏显示共用） */
    val LOCK_DISPLAY_ITEMS: Map<String, String> = linkedMapOf(
        LOCK_DISPLAY_ITEM_TIME to "时间",
        LOCK_DISPLAY_ITEM_DATE to "日期",
        LOCK_DISPLAY_ITEM_STATUS to "充放电状态",
        LOCK_DISPLAY_ITEM_BATTERY to "电量百分比",
        LOCK_DISPLAY_ITEM_POWER to "功率",
        LOCK_DISPLAY_ITEM_CURRENT to "电流",
        LOCK_DISPLAY_ITEM_VOLTAGE to "电压",
        LOCK_DISPLAY_ITEM_TEMP to "温度",
        LOCK_DISPLAY_ITEM_HEALTH to "电池健康度",
        LOCK_DISPLAY_ITEM_CAPACITY to "估计容量",
        LOCK_DISPLAY_ITEM_SESSION to "本次充放电量"
    )

    val DEFAULT_LOCK_DISPLAY_ITEMS: Set<String> = setOf(
        LOCK_DISPLAY_ITEM_TIME,
        LOCK_DISPLAY_ITEM_STATUS,
        LOCK_DISPLAY_ITEM_BATTERY,
        LOCK_DISPLAY_ITEM_POWER,
        LOCK_DISPLAY_ITEM_CURRENT,
        LOCK_DISPLAY_ITEM_TEMP
    )

    fun getScreenOnInterval(context: Context): Long =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getLong(KEY_SCREEN_ON, DEFAULT_SCREEN_ON_MS)

    fun getScreenOffInterval(context: Context): Long =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getLong(KEY_SCREEN_OFF, DEFAULT_SCREEN_OFF_MS)

    fun setScreenOnInterval(context: Context, ms: Long) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit().putLong(KEY_SCREEN_ON, ms).apply()
    }

    fun setScreenOffInterval(context: Context, ms: Long) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit().putLong(KEY_SCREEN_OFF, ms).apply()
    }

    /** 手动指定设计容量（mAh），0 表示自动（使用 BMS 读取值） */
    fun getDesignCapacityOverride(context: Context): Int =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getInt(KEY_DESIGN_CAPACITY, 0)

    fun setDesignCapacityOverride(context: Context, mah: Int) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit().putInt(KEY_DESIGN_CAPACITY, mah).apply()
    }

    /** 是否为双芯电池（系统通常只报告单芯电流，需要 ×2 换算） */
    fun isDualCell(context: Context): Boolean =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_DUAL_CELL, false)

    fun setDualCell(context: Context, dual: Boolean) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit().putBoolean(KEY_DUAL_CELL, dual).apply()
    }

    /** 锁屏显示触发方式 */
    fun getLockDisplayTrigger(context: Context): Int =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getInt(KEY_LOCK_DISPLAY_TRIGGER, LOCK_DISPLAY_TRIGGER_OFF)

    fun setLockDisplayTrigger(context: Context, trigger: Int) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit().putInt(KEY_LOCK_DISPLAY_TRIGGER, trigger).apply()
    }

    /** 锁屏显示项集合 */
    fun getLockDisplayItems(context: Context): Set<String> {
        val stored = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getStringSet(KEY_LOCK_DISPLAY_ITEMS, null)
        return stored?.toSet() ?: DEFAULT_LOCK_DISPLAY_ITEMS
    }

    fun setLockDisplayItems(context: Context, items: Set<String>) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit().putStringSet(KEY_LOCK_DISPLAY_ITEMS, items.toSet()).apply()
    }

    /** 锁屏显示多久后进一步变暗，0 表示不变暗 */
    fun getLockDisplayDimAfter(context: Context): Long =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getLong(KEY_LOCK_DISPLAY_DIM_AFTER, 0L)

    fun setLockDisplayDimAfter(context: Context, ms: Long) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit().putLong(KEY_LOCK_DISPLAY_DIM_AFTER, ms).apply()
    }
}
