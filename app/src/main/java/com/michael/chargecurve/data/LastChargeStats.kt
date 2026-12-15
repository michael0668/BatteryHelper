package com.michael.chargecurve.data

/** 上一次充电的统计（从 samples 聚合最近一次充电 session 的充电部分） */
data class LastChargeStats(
    val screenOnMah: Float,
    val screenOffMah: Float,
    val screenOnSec: Long,
    val screenOffSec: Long,
    val startTime: Long
)
