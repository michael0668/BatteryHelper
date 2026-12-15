package com.michael.chargecurve.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [Session::class, Sample::class],
    version = 3,
    exportSchema = false
)
abstract class ChargeDatabase : RoomDatabase() {

    abstract fun sessionDao(): SessionDao
    abstract fun sampleDao(): SampleDao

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

        fun get(context: Context): ChargeDatabase =
            INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    ChargeDatabase::class.java,
                    "charge.db"
                )
                    .addMigrations(MIGRATION_2_3)
                    .fallbackToDestructiveMigration()
                    .build().also { INSTANCE = it }
            }
    }
}
