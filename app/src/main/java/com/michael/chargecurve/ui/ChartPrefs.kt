package com.michael.chargecurve.ui

import android.content.Context

/** 曲线筛选配置（统一存储，曲线图标签页与历史详情页共享） */
object ChartPrefs {
    private const val PREFS_NAME = "chart_prefs"
    private const val KEY_SELECTED = "selected_metrics"

    /** 读取勾选的指标，无记录时默认全选 */
    fun loadSelection(context: Context): Set<Metric> {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val selected = prefs.getStringSet(KEY_SELECTED, null)
        return if (selected.isNullOrEmpty()) {
            Metric.values().toSet()
        } else {
            Metric.values().filter { it.name in selected }.toSet()
        }
    }

    fun saveSelection(context: Context, metrics: Set<Metric>) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit().putStringSet(KEY_SELECTED, metrics.map { it.name }.toSet()).apply()
    }
}
