package com.michael.chargecurve.service

/**
 * 本次充电周期的统计（从开始充电累计）。
 *
 * @param screenOnMah  亮屏累计充入的毫安时
 * @param screenOffMah 息屏累计充入的毫安时
 * @param screenOnSec  亮屏累计时长（秒）
 * @param screenOffSec 息屏累计时长（秒）
 * @param startTime    本次充电开始时间戳
 */
data class ChargeStats(
    val screenOnMah: Float = 0f,
    val screenOffMah: Float = 0f,
    val screenOnSec: Long = 0,
    val screenOffSec: Long = 0,
    val startTime: Long = 0
)
