package com.michael.chargecurve.data

import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * 一次充电会话。从检测到充电开始，到断开充电或充满结束。
 */
@Entity(tableName = "sessions")
data class Session(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val startTime: Long,
    val endTime: Long?,
    val startCapacity: Int,
    val endCapacity: Int?,
    val startTempC: Float,
    /** 会话类型：true=充电段，false=放电段 */
    val charging: Boolean = false,
    /** 充满耗时（毫秒）：从充电开始到首次电量 100% 或充电电流为 0；未充满为空 */
    val fullChargeDurationMs: Long? = null
)
