package com.michael.chargecurve.data

/**
 * 一个会话的充放电统计（由 samples 聚合得到）。
 */
data class SessionStats(
    val sessionId: Long,
    val chargeMah: Float,
    val dischargeMah: Float,
    val screenOnSec: Long,
    val screenOffSec: Long,
    // 充电细分：屏幕开/关
    val chargeOnMah: Float = 0f,
    val chargeOffMah: Float = 0f,
    val chargeOnSec: Long = 0,
    val chargeOffSec: Long = 0,
    // 放电细分：屏幕开/关
    val dischargeOnMah: Float = 0f,
    val dischargeOffMah: Float = 0f,
    val dischargeOnSec: Long = 0,
    val dischargeOffSec: Long = 0
)
