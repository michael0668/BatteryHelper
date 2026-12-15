package com.michael.chargecurve.data

import android.content.Context

/** 采样频率等设置（SharedPreferences） */
object SettingsPrefs {
    private const val PREFS_NAME = "settings"
    private const val KEY_SCREEN_ON = "interval_screen_on"
    private const val KEY_SCREEN_OFF = "interval_screen_off"
    private const val KEY_DESIGN_CAPACITY = "design_capacity_mah"
    private const val KEY_DUAL_CELL = "dual_cell"

    const val DEFAULT_SCREEN_ON_MS = 1000L
    const val DEFAULT_SCREEN_OFF_MS = 5000L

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
}
