package com.michael.chargecurve.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface SessionDao {

    @Insert
    suspend fun insert(session: Session): Long

    @Update
    suspend fun update(session: Session)

    /** 当前进行中的会话（endTime 为空） */
    @Query("SELECT * FROM sessions WHERE endTime IS NULL LIMIT 1")
    suspend fun getActiveSession(): Session?

    /** 按开始时间倒序返回全部会话 */
    @Query("SELECT * FROM sessions ORDER BY startTime DESC")
    fun observeAll(): Flow<List<Session>>

    /** 按开始时间升序返回全部会话（导出备份使用） */
    @Query("SELECT * FROM sessions ORDER BY startTime ASC")
    suspend fun getAll(): List<Session>

    @Query("SELECT * FROM sessions WHERE id = :id")
    suspend fun getById(id: Long): Session?

    /** 修复旧会话类型：按采样中充电占比推断 */
    @Query("""
        UPDATE sessions SET charging = 1 WHERE charging = 0 AND id IN (
            SELECT sessionId FROM samples GROUP BY sessionId
            HAVING SUM(CASE WHEN charging = 1 THEN 1 ELSE 0 END) > SUM(CASE WHEN charging = 0 THEN 1 ELSE 0 END)
        )
    """)
    suspend fun fixSessionTypes()

    /** 结束所有遗留的进行中会话，并用各会话最后采样电量补全末态（服务异常退出后清理用） */
    @Query("""
        UPDATE sessions SET
            endTime = :endTime,
            endCapacity = COALESCE(
                (SELECT capacity FROM samples WHERE samples.sessionId = sessions.id ORDER BY timestamp DESC LIMIT 1),
                startCapacity
            )
        WHERE endTime IS NULL
    """)
    suspend fun closeActiveSessions(endTime: Long)

    /** 补全历史遗留的 endCapacity 为空的会话 */
    @Query("""
        UPDATE sessions SET
            endCapacity = COALESCE(
                (SELECT capacity FROM samples WHERE samples.sessionId = sessions.id ORDER BY timestamp DESC LIMIT 1),
                startCapacity
            )
        WHERE endCapacity IS NULL
    """)
    suspend fun repairEndCapacity()
}
