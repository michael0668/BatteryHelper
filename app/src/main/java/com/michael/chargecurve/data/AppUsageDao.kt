package com.michael.chargecurve.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query

@Dao
interface AppUsageDao {

    /** 累加已有记录的前后台时长与放电量，返回影响行数 */
    @Query(
        "UPDATE app_usage SET seconds = seconds + :deltaSeconds, mah = mah + :deltaMah, " +
            "bgSeconds = bgSeconds + :deltaBgSeconds, bgMah = bgMah + :deltaBgMah " +
            "WHERE sessionId = :sessionId AND packageName = :pkg"
    )
    suspend fun addUsage(
        sessionId: Long,
        pkg: String,
        deltaSeconds: Long,
        deltaMah: Float,
        deltaBgSeconds: Long,
        deltaBgMah: Float
    ): Int

    @Insert
    suspend fun insert(usage: AppUsage)

    @Insert
    suspend fun insertAll(usages: List<AppUsage>)

    /** 某会话的应用使用记录，按放电量与使用时长降序 */
    @Query("SELECT * FROM app_usage WHERE sessionId = :sessionId ORDER BY mah DESC, seconds DESC")
    suspend fun getBySession(sessionId: Long): List<AppUsage>
}
