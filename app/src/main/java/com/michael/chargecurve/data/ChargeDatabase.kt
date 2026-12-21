package com.michael.chargecurve.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [Session::class, Sample::class, AppUsage::class],
    version = 12,
    exportSchema = false
)
abstract class ChargeDatabase : RoomDatabase() {

    abstract fun sessionDao(): SessionDao
    abstract fun sampleDao(): SampleDao
    abstract fun appUsageDao(): AppUsageDao

    companion object {
        @Volatile
        private var INSTANCE: ChargeDatabase? = null

        /** 2→3：会话增加充电/放电类型字段 */
        private val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE sessions ADD COLUMN charging INTEGER NOT NULL DEFAULT 0")
                // 旧会话按采样中充电占比推断类型
                db.execSQL(
                    "UPDATE sessions SET charging = 1 WHERE id IN (" +
                        "SELECT sessionId FROM samples GROUP BY sessionId " +
                        "HAVING SUM(CASE WHEN charging = 1 THEN 1 ELSE 0 END) > SUM(CASE WHEN charging = 0 THEN 1 ELSE 0 END))"
                )
            }
        }

        /** 3→4：新增应用使用记录表 */
        private val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `app_usage` (" +
                        "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "`sessionId` INTEGER NOT NULL, " +
                        "`packageName` TEXT NOT NULL, " +
                        "`seconds` INTEGER NOT NULL, " +
                        "FOREIGN KEY(`sessionId`) REFERENCES `sessions`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE)"
                )
                db.execSQL(
                    "CREATE UNIQUE INDEX IF NOT EXISTS `index_app_usage_sessionId_packageName` " +
                        "ON `app_usage` (`sessionId`, `packageName`)"
                )
            }
        }

        /** 4→5：采样点增加实际时长字段（按采样间隔加权统计） */
        private val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE samples ADD COLUMN intervalMs INTEGER NOT NULL DEFAULT 1000")
            }
        }

        /** 5→6：用相邻采样时间戳差值回填实际采样间隔，修正旧数据的历史统计 */
        private val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                val cursor = db.query(
                    "SELECT id, sessionId, timestamp, intervalMs FROM samples " +
                        "ORDER BY sessionId ASC, timestamp ASC"
                )
                var lastSession = -1L
                var lastTimestamp = 0L
                val updates = ArrayList<Pair<Long, Long>>()
                while (cursor.moveToNext()) {
                    val id = cursor.getLong(0)
                    val sessionId = cursor.getLong(1)
                    val ts = cursor.getLong(2)
                    val oldInterval = cursor.getLong(3)
                    val dt = if (sessionId != lastSession) {
                        // 每个会话第一条保留原值
                        oldInterval
                    } else {
                        (ts - lastTimestamp).coerceIn(1000L, 300_000L)
                    }
                    if (dt != oldInterval) updates.add(id to dt)
                    lastSession = sessionId
                    lastTimestamp = ts
                }
                cursor.close()
                for ((id, dt) in updates) {
                    db.execSQL("UPDATE samples SET intervalMs = ? WHERE id = ?", arrayOf<Any>(dt, id))
                }
            }
        }

        /** 6→7：会话增加充满耗时字段，并按采样补算旧充电会话的充满耗时 */
        private val MIGRATION_6_7 = object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE sessions ADD COLUMN fullChargeDurationMs INTEGER")
                // 旧充电会话：首次电量 100% 或电流为 0（排除刚开始 1 秒内的 0 电流误判）的耗时
                db.execSQL(
                    "UPDATE sessions SET fullChargeDurationMs = (" +
                        "SELECT MIN(s.timestamp) - sessions.startTime FROM samples s " +
                        "WHERE s.sessionId = sessions.id AND s.charging = 1 " +
                        "AND (s.capacity >= 100 OR (s.currentMa = 0 AND s.timestamp - sessions.startTime >= 1000))" +
                        ") WHERE charging = 1 AND fullChargeDurationMs IS NULL"
                )
            }
        }

        /** 7→8：充满耗时去掉"电流为 0"的误判条件，旧充电会话按电量达到 100% 重算 */
        private val MIGRATION_7_8 = object : Migration(7, 8) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "UPDATE sessions SET fullChargeDurationMs = (" +
                        "SELECT MIN(s.timestamp) - sessions.startTime FROM samples s " +
                        "WHERE s.sessionId = sessions.id AND s.charging = 1 AND s.capacity >= 100" +
                        ") WHERE charging = 1"
                )
            }
        }

        /** 8→9：修复旧版本把 0.1℃ 原始值（≤200）误存为 60~200℃ 的温度数据 */
        private val MIGRATION_8_9 = object : Migration(8, 9) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "UPDATE samples SET tempC = tempC / 10.0 " +
                        "WHERE tempC > 60 AND tempC <= 200"
                )
                db.execSQL(
                    "UPDATE sessions SET startTempC = startTempC / 10.0 " +
                        "WHERE startTempC > 60 AND startTempC <= 200"
                )
            }
        }

        /** 9→10：应用耗电记录增加放电量（mAh）字段，用于统计应用放电速度 */
        private val MIGRATION_9_10 = object : Migration(9, 10) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE app_usage ADD COLUMN mah REAL NOT NULL DEFAULT 0")
            }
        }

        /** 10→11：应用耗电记录增加后台放电量（mAh）字段 */
        private val MIGRATION_10_11 = object : Migration(10, 11) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE app_usage ADD COLUMN bgMah REAL NOT NULL DEFAULT 0")
            }
        }

        /** 11→12：应用耗电记录增加后台运行时长（秒）字段 */
        private val MIGRATION_11_12 = object : Migration(11, 12) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE app_usage ADD COLUMN bgSeconds INTEGER NOT NULL DEFAULT 0")
            }
        }

        fun get(context: Context): ChargeDatabase =
            INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    ChargeDatabase::class.java,
                    "charge.db"
                )
                    .addMigrations(MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7, MIGRATION_7_8, MIGRATION_8_9, MIGRATION_9_10, MIGRATION_10_11, MIGRATION_11_12)
                    .fallbackToDestructiveMigration()
                    .build().also { INSTANCE = it }
            }
    }
}
