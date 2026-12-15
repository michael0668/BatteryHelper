package com.michael.chargecurve.data

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * 单个采样点。充电时功率为正，放电时功率为负。
 *
 * @param voltageMv 电池电压，单位 mV
 * @param currentMa 电池电流，单位 mA，取绝对值（方向由 [charging] 决定）
 * @param powerMw   计算功率，单位 mW，充电为正、放电为负
 * @param tempC     电池温度，单位摄氏度
 * @param capacity  电量百分比 0-100
 * @param charging  是否处于充电状态
 * @param screenOn  采样时屏幕是否亮起
 */
@Entity(
    tableName = "samples",
    indices = [Index("sessionId")],
    foreignKeys = [ForeignKey(
        entity = Session::class,
        parentColumns = ["id"],
        childColumns = ["sessionId"],
        onDelete = ForeignKey.CASCADE
    )]
)
data class Sample(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val sessionId: Long,
    val timestamp: Long,
    val voltageMv: Int,
    val currentMa: Int,
    val powerMw: Int,
    val tempC: Float,
    val capacity: Int,
    val charging: Boolean,
    val screenOn: Boolean
)
