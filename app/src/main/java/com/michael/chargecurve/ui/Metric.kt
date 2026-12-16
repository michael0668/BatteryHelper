package com.michael.chargecurve.ui

import androidx.annotation.ColorRes
import androidx.annotation.StringRes
import com.michael.chargecurve.R
import com.michael.chargecurve.data.Sample

/**
 * 可绘制为曲线的指标。extract 从采样点中提取实际值（带真实单位）。
 * [min]/[max] 为该指标用于进度条可视化的典型取值范围。
 */
enum class Metric(
    @StringRes val labelRes: Int,
    @ColorRes val colorRes: Int,
    val unit: String,
    val min: Float,
    val max: Float,
    val extract: (Sample) -> Float
) {
    POWER(R.string.metric_power, R.color.power, "W", -20f, 20f, { s -> s.powerMw / 1000f }),
    VOLTAGE(R.string.metric_voltage, R.color.voltage, "mV", 3000f, 4500f, { s -> s.voltageMv.toFloat() }),
    CURRENT(R.string.metric_current, R.color.current, "mA", 0f, 6000f, { s -> s.currentMa.toFloat() }),
    TEMP(R.string.metric_temp, R.color.temp, "℃", 20f, 50f, { s -> s.tempC }),
    CAPACITY(R.string.metric_capacity, R.color.capacity, "%", 0f, 100f, { s -> s.capacity.toFloat() });

    /** 将值映射到 0-100 用于进度条显示 */
    fun progress(value: Float): Int {
        val p = ((value - min) / (max - min) * 100).toInt()
        return p.coerceIn(0, 100)
    }
}
