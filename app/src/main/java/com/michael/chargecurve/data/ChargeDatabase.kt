package com.michael.chargecurve.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [Session::class, Sample::class, AppUsage::class],
    version = 4,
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

        fun get(context: Context): ChargeDatabase =
            INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    ChargeDatabase::class.java,
                    "charge.db"
                )
                    .addMigrations(MIGRATION_2_3, MIGRATION_3_4)
                    .fallbackToDestructiveMigration()
                    .build().also { INSTANCE = it }
            }
    }
}
