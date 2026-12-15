package com.michael.chargecurve.data

/**
 * 按时间粒度（天/周/月）聚合的充放电量。
 * period 为分组键，如 "2026-12-15"（天）、"2026-50"（周）、"2026-12"（月）。
 */
data class PeriodStats(
    val period: String,
    val chargeMah: Float,
    val dischargeMah: Float
)
