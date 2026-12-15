package com.michael.chargecurve.data

/**
 * 一个会话的充放电统计（由 samples 聚合得到）。
 */
data class SessionStats(
    val sessionId: Long,
    val chargeMah: Float,
    val dischargeMah: Float,
    val screenOnSec: Long,
    val screenOffSec: Long
)
