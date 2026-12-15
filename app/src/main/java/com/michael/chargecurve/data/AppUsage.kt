package com.michael.chargecurve.data

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * 某个会话内单个应用的前台使用时长（秒）。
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
    val seconds: Long
)
