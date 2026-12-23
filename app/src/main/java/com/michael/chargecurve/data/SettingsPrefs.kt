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
    private const val KEY_WEBDAV_NAME = "webdav_name"
    private const val KEY_WEBDAV_URL = "webdav_url"
    private const val KEY_WEBDAV_USERNAME = "webdav_username"
    private const val KEY_WEBDAV_PASSWORD = "webdav_password"
    private const val KEY_WEBDAV_PATH = "webdav_path"
    private const val KEY_WEBDAV_FREQUENCY = "webdav_frequency"
    private const val KEY_WEBDAV_LAST_BACKUP = "webdav_last_backup"
    private const val KEY_WEBDAV_LAST_ATTEMPT = "webdav_last_attempt"

    const val WEBDAV_FREQ_MANUAL = 0L
    const val WEBDAV_FREQ_SESSION_END = -1L
    const val WEBDAV_FREQ_1_HOUR = 60L * 60 * 1000
    const val WEBDAV_FREQ_6_HOURS = 6 * WEBDAV_FREQ_1_HOUR
    const val WEBDAV_FREQ_12_HOURS = 12 * WEBDAV_FREQ_1_HOUR
    const val WEBDAV_FREQ_DAILY = 24 * WEBDAV_FREQ_1_HOUR
    const val WEBDAV_FREQ_3_DAYS = 3 * WEBDAV_FREQ_DAILY
    const val WEBDAV_FREQ_WEEKLY = 7 * WEBDAV_FREQ_DAILY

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

    /** WebDAV 备份配置 */
    fun getWebDavConfig(context: Context): WebDavConfig {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return WebDavConfig(
            name = prefs.getString(KEY_WEBDAV_NAME, "") ?: "",
            url = prefs.getString(KEY_WEBDAV_URL, "") ?: "",
            username = prefs.getString(KEY_WEBDAV_USERNAME, "") ?: "",
            password = prefs.getString(KEY_WEBDAV_PASSWORD, "") ?: "",
            storagePath = prefs.getString(KEY_WEBDAV_PATH, "BatteryHelper") ?: "BatteryHelper"
        )
    }

    fun setWebDavConfig(context: Context, config: WebDavConfig) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_WEBDAV_NAME, config.name)
            .putString(KEY_WEBDAV_URL, config.url)
            .putString(KEY_WEBDAV_USERNAME, config.username)
            .putString(KEY_WEBDAV_PASSWORD, config.password)
            .putString(KEY_WEBDAV_PATH, config.storagePath)
            .apply()
    }

    /** WebDAV 自动备份频率：0 手动，-1 每次会话结束，正数为间隔毫秒 */
    fun getWebDavBackupFrequency(context: Context): Long =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getLong(KEY_WEBDAV_FREQUENCY, WEBDAV_FREQ_MANUAL)

    fun setWebDavBackupFrequency(context: Context, frequency: Long) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit().putLong(KEY_WEBDAV_FREQUENCY, frequency).apply()
    }

    fun getWebDavLastBackupTime(context: Context): Long =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getLong(KEY_WEBDAV_LAST_BACKUP, 0L)

    fun setWebDavLastBackupTime(context: Context, time: Long) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit().putLong(KEY_WEBDAV_LAST_BACKUP, time).apply()
    }

    fun getWebDavLastAttemptTime(context: Context): Long =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getLong(KEY_WEBDAV_LAST_ATTEMPT, 0L)

    fun setWebDavLastAttemptTime(context: Context, time: Long) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit().putLong(KEY_WEBDAV_LAST_ATTEMPT, time).apply()
    }
}
