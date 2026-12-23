package com.michael.chargecurve.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface SampleDao {

    @Insert
    suspend fun insert(sample: Sample): Long

    @Insert
    suspend fun insertAll(samples: List<Sample>)

    /** 按时间升序返回某会话全部采样点（历史曲线） */
    @Query("SELECT * FROM samples WHERE sessionId = :sessionId ORDER BY timestamp ASC")
    suspend fun getBySession(sessionId: Long): List<Sample>

    /** 观察某会话最近 [limit] 条采样点 */
    @Query("SELECT * FROM samples WHERE sessionId = :sessionId ORDER BY timestamp DESC LIMIT :limit")
    fun observeLatest(sessionId: Long, limit: Int): Flow<List<Sample>>

    /** 某会话最近一条采样点（用于结束会话时记录末态） */
    @Query("SELECT * FROM samples WHERE sessionId = :sessionId ORDER BY timestamp DESC LIMIT 1")
    suspend fun getLast(sessionId: Long): Sample?

    /** 单会话充放电统计（含屏幕开/关细分，按采样实际时长 intervalMs 加权） */
    @Query("""
        SELECT sessionId,
               COALESCE(SUM(CASE WHEN charging = 1 THEN currentMa * intervalMs ELSE 0 END), 0) / 3600000.0 AS chargeMah,
               COALESCE(SUM(CASE WHEN charging = 0 THEN currentMa * intervalMs ELSE 0 END), 0) / 3600000.0 AS dischargeMah,
               COALESCE(SUM(CASE WHEN screenOn = 1 THEN intervalMs ELSE 0 END), 0) / 1000 AS screenOnSec,
               COALESCE(SUM(CASE WHEN screenOn = 0 THEN intervalMs ELSE 0 END), 0) / 1000 AS screenOffSec,
               COALESCE(SUM(CASE WHEN charging = 1 AND screenOn = 1 THEN currentMa * intervalMs ELSE 0 END), 0) / 3600000.0 AS chargeOnMah,
               COALESCE(SUM(CASE WHEN charging = 1 AND screenOn = 0 THEN currentMa * intervalMs ELSE 0 END), 0) / 3600000.0 AS chargeOffMah,
               COALESCE(SUM(CASE WHEN charging = 1 AND screenOn = 1 THEN intervalMs ELSE 0 END), 0) / 1000 AS chargeOnSec,
               COALESCE(SUM(CASE WHEN charging = 1 AND screenOn = 0 THEN intervalMs ELSE 0 END), 0) / 1000 AS chargeOffSec,
               COALESCE(SUM(CASE WHEN charging = 0 AND screenOn = 1 THEN currentMa * intervalMs ELSE 0 END), 0) / 3600000.0 AS dischargeOnMah,
               COALESCE(SUM(CASE WHEN charging = 0 AND screenOn = 0 THEN currentMa * intervalMs ELSE 0 END), 0) / 3600000.0 AS dischargeOffMah,
               COALESCE(SUM(CASE WHEN charging = 0 AND screenOn = 1 THEN intervalMs ELSE 0 END), 0) / 1000 AS dischargeOnSec,
               COALESCE(SUM(CASE WHEN charging = 0 AND screenOn = 0 THEN intervalMs ELSE 0 END), 0) / 1000 AS dischargeOffSec
        FROM samples
        WHERE sessionId = :sessionId
        GROUP BY sessionId
    """)
    suspend fun getStats(sessionId: Long): SessionStats?

    /** 观察全部会话的充放电统计（随采样表变化自动刷新） */
    @Query("""
        SELECT sessionId,
               COALESCE(SUM(CASE WHEN charging = 1 THEN currentMa * intervalMs ELSE 0 END), 0) / 3600000.0 AS chargeMah,
               COALESCE(SUM(CASE WHEN charging = 0 THEN currentMa * intervalMs ELSE 0 END), 0) / 3600000.0 AS dischargeMah,
               COALESCE(SUM(CASE WHEN screenOn = 1 THEN intervalMs ELSE 0 END), 0) / 1000 AS screenOnSec,
               COALESCE(SUM(CASE WHEN screenOn = 0 THEN intervalMs ELSE 0 END), 0) / 1000 AS screenOffSec,
               COALESCE(SUM(CASE WHEN charging = 1 AND screenOn = 1 THEN currentMa * intervalMs ELSE 0 END), 0) / 3600000.0 AS chargeOnMah,
               COALESCE(SUM(CASE WHEN charging = 1 AND screenOn = 0 THEN currentMa * intervalMs ELSE 0 END), 0) / 3600000.0 AS chargeOffMah,
               COALESCE(SUM(CASE WHEN charging = 1 AND screenOn = 1 THEN intervalMs ELSE 0 END), 0) / 1000 AS chargeOnSec,
               COALESCE(SUM(CASE WHEN charging = 1 AND screenOn = 0 THEN intervalMs ELSE 0 END), 0) / 1000 AS chargeOffSec,
               COALESCE(SUM(CASE WHEN charging = 0 AND screenOn = 1 THEN currentMa * intervalMs ELSE 0 END), 0) / 3600000.0 AS dischargeOnMah,
               COALESCE(SUM(CASE WHEN charging = 0 AND screenOn = 0 THEN currentMa * intervalMs ELSE 0 END), 0) / 3600000.0 AS dischargeOffMah,
               COALESCE(SUM(CASE WHEN charging = 0 AND screenOn = 1 THEN intervalMs ELSE 0 END), 0) / 1000 AS dischargeOnSec,
               COALESCE(SUM(CASE WHEN charging = 0 AND screenOn = 0 THEN intervalMs ELSE 0 END), 0) / 1000 AS dischargeOffSec
        FROM samples
        GROUP BY sessionId
    """)
    fun observeAllStats(): Flow<List<SessionStats>>

    /** 按天聚合的充放电量（本地时区） */
    @Query("""
        SELECT date(timestamp / 1000, 'unixepoch', 'localtime') AS period,
               COALESCE(SUM(CASE WHEN charging = 1 THEN currentMa * intervalMs ELSE 0 END), 0) / 3600000.0 AS chargeMah,
               COALESCE(SUM(CASE WHEN charging = 0 THEN currentMa * intervalMs ELSE 0 END), 0) / 3600000.0 AS dischargeMah
        FROM samples
        GROUP BY period
        ORDER BY period ASC
    """)
    suspend fun getDailyStats(): List<PeriodStats>

    /** 按周聚合的充放电量 */
    @Query("""
        SELECT strftime('%Y-%W', timestamp / 1000, 'unixepoch', 'localtime') AS period,
               COALESCE(SUM(CASE WHEN charging = 1 THEN currentMa * intervalMs ELSE 0 END), 0) / 3600000.0 AS chargeMah,
               COALESCE(SUM(CASE WHEN charging = 0 THEN currentMa * intervalMs ELSE 0 END), 0) / 3600000.0 AS dischargeMah
        FROM samples
        GROUP BY period
        ORDER BY period ASC
    """)
    suspend fun getWeeklyStats(): List<PeriodStats>

    /** 按月聚合的充放电量 */
    @Query("""
        SELECT strftime('%Y-%m', timestamp / 1000, 'unixepoch', 'localtime') AS period,
               COALESCE(SUM(CASE WHEN charging = 1 THEN currentMa * intervalMs ELSE 0 END), 0) / 3600000.0 AS chargeMah,
               COALESCE(SUM(CASE WHEN charging = 0 THEN currentMa * intervalMs ELSE 0 END), 0) / 3600000.0 AS dischargeMah
        FROM samples
        GROUP BY period
        ORDER BY period ASC
    """)
    suspend fun getMonthlyStats(): List<PeriodStats>

    /** 上一次充电的统计（最近一次充电 session 的充电部分） */
    @Query("""
        SELECT
            COALESCE(SUM(CASE WHEN screenOn = 1 THEN currentMa * intervalMs ELSE 0 END), 0) / 3600000.0 AS screenOnMah,
            COALESCE(SUM(CASE WHEN screenOn = 0 THEN currentMa * intervalMs ELSE 0 END), 0) / 3600000.0 AS screenOffMah,
            COALESCE(SUM(CASE WHEN screenOn = 1 THEN intervalMs ELSE 0 END), 0) / 1000 AS screenOnSec,
            COALESCE(SUM(CASE WHEN screenOn = 0 THEN intervalMs ELSE 0 END), 0) / 1000 AS screenOffSec,
            COALESCE(MIN(timestamp), 0) AS startTime
        FROM samples
        WHERE charging = 1 AND sessionId = (
            SELECT sessionId FROM samples WHERE charging = 1 ORDER BY timestamp DESC LIMIT 1
        )
    """)
    suspend fun getLastChargeStats(): LastChargeStats?

    @Query("DELETE FROM samples WHERE sessionId = :sessionId")
    suspend fun deleteBySession(sessionId: Long)
}
