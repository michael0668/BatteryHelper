package com.michael.chargecurve.data

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * 某个会话内单个应用的前后台使用时长（秒）与放电量估算（mAh）。
 * [mah] 为前台期间按实际电流采样归因的放电量，旧数据可能为 0；
 * [bgMah] 为系统 BatteryStats 估算的后台放电量，[bgSeconds] 为后台运行时长。
 */
@Entity(
    tableName = "app_usage",
    indices = [Index(value = ["sessionId", "packageName"], unique = true)],
    foreignKeys = [ForeignKey(
        entity = Session::class,
        parentColumns = ["id"],
        childColumns = ["sessionId"],
        onDelete = ForeignKey.CASCADE
    )]
)
data class AppUsage(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val sessionId: Long,
    val packageName: String,
    val seconds: Long,
    val mah: Float = 0f,
    val bgMah: Float = 0f,
    val bgSeconds: Long = 0
)

/** 当前放电会话中单个应用的实时统计（秒 + mAh） */
data class AppUsageStat(
    val seconds: Long = 0,
    val mah: Float = 0f,
    val bgMah: Float = 0f,
    val bgSeconds: Long = 0
)
