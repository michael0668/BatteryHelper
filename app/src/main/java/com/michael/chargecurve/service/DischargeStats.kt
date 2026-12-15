package com.michael.chargecurve.service

/**
 * 本次放电周期的使用统计（从拔掉充电器开始累计）。
 *
 * @param screenOnMah  亮屏累计消耗的毫安时
 * @param screenOffMah 息屏累计消耗的毫安时
 * @param screenOnSec  亮屏累计时长（秒）
 * @param screenOffSec 息屏累计时长（秒）
 */
data class DischargeStats(
    val screenOnMah: Float = 0f,
    val screenOffMah: Float = 0f,
    val screenOnSec: Long = 0,
    val screenOffSec: Long = 0
)
