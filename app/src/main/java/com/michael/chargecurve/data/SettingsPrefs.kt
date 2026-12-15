package com.michael.chargecurve.data

import android.content.Context

/** 采样频率等设置（SharedPreferences） */
object SettingsPrefs {
    private const val PREFS_NAME = "settings"
    private const val KEY_SCREEN_ON = "interval_screen_on"
    private const val KEY_SCREEN_OFF = "interval_screen_off"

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
}
