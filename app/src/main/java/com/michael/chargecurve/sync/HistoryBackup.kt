package com.michael.chargecurve.sync

import android.util.JsonReader
import android.util.JsonToken
import android.util.JsonWriter
import androidx.room.withTransaction
import com.michael.chargecurve.data.AppUsage
import com.michael.chargecurve.data.ChargeDatabase
import com.michael.chargecurve.data.Sample
import com.michael.chargecurve.data.Session
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

/** 历史记录备份：流式读写 gzip JSON，避免大历史数据在内存中构建完整 JSON 对象 */
object HistoryBackup {

    const val FILE_NAME = "battery_helper_history.json.gz"
    private const val FORMAT_VERSION = 1

    data class BackupResult(val bytes: ByteArray, val sessionCount: Int)
    data class RestoreResult(val added: Int, val skipped: Int)

    private data class BackupSession(
        val session: Session,
        val samples: List<Sample>,
        val usages: List<AppUsage>
    )

    /** 导出已结束的会话及其采样与应用耗电 */
    suspend fun export(db: ChargeDatabase): BackupResult {
        val sessions = db.sessionDao().getAll().filter { it.endTime != null }
        val out = ByteArrayOutputStream()
        GZIPOutputStream(out).use { gzip ->
            val writer = JsonWriter(OutputStreamWriter(gzip, Charsets.UTF_8))
            writer.beginObject()
            writer.name("app").value("BatteryHelper")
            writer.name("version").value(FORMAT_VERSION)
            writer.name("exportedAt").value(System.currentTimeMillis())
            writer.name("sessions")
            writer.beginArray()
            for (session in sessions) {
                writer.beginObject()
                writer.name("startTime").value(session.startTime)
                writer.name("endTime")
                if (session.endTime == null) writer.nullValue() else writer.value(session.endTime)
                writer.name("startCapacity").value(session.startCapacity.toLong())
                writer.name("endCapacity")
                if (session.endCapacity == null) writer.nullValue() else writer.value(session.endCapacity.toLong())
                writer.name("startTempC").value(session.startTempC.toDouble())
                writer.name("charging").value(session.charging)
                writer.name("fullChargeDurationMs")
                if (session.fullChargeDurationMs == null) writer.nullValue()
                else writer.value(session.fullChargeDurationMs)

                writer.name("samples")
                writer.beginArray()
                for (sample in db.sampleDao().getBySession(session.id)) {
                    writer.beginObject()
                    writer.name("timestamp").value(sample.timestamp)
                    writer.name("intervalMs").value(sample.intervalMs)
                    writer.name("voltageMv").value(sample.voltageMv.toLong())
                    writer.name("currentMa").value(sample.currentMa.toLong())
                    writer.name("powerMw").value(sample.powerMw.toLong())
                    writer.name("tempC").value(sample.tempC.toDouble())
                    writer.name("capacity").value(sample.capacity.toLong())
                    writer.name("charging").value(sample.charging)
                    writer.name("screenOn").value(sample.screenOn)
                    writer.endObject()
                }
                writer.endArray()

                writer.name("appUsage")
                writer.beginArray()
                for (usage in db.appUsageDao().getBySession(session.id)) {
                    writer.beginObject()
                    writer.name("packageName").value(usage.packageName)
                    writer.name("seconds").value(usage.seconds)
                    writer.name("mah").value(usage.mah.toDouble())
                    writer.name("bgMah").value(usage.bgMah.toDouble())
                    writer.name("bgSeconds").value(usage.bgSeconds)
                    writer.endObject()
                }
                writer.endArray()
                writer.endObject()
            }
            writer.endArray()
            writer.endObject()
            writer.flush()
        }
        return BackupResult(out.toByteArray(), sessions.size)
    }

    /** 恢复备份：按会话开始时间与充放电类型去重合并 */
    suspend fun restore(db: ChargeDatabase, bytes: ByteArray): RestoreResult {
        val reader = JsonReader(
            InputStreamReader(
                GZIPInputStream(ByteArrayInputStream(bytes)),
                Charsets.UTF_8
            )
        )
        return db.withTransaction {
            val existing = db.sessionDao().getAll()
                .map { it.startTime to it.charging }
                .toMutableSet()
            var added = 0
            var skipped = 0
            reader.beginObject()
            while (reader.hasNext()) {
                when (reader.nextName()) {
                    "sessions" -> {
                        reader.beginArray()
                        while (reader.hasNext()) {
                            val backupSession = readSession(reader)
                            val session = backupSession.session
                            if (session.startTime <= 0L || session.endTime == null ||
                                !existing.add(session.startTime to session.charging)
                            ) {
                                skipped++
                                continue
                            }
                            val newId = db.sessionDao().insert(session)
                            val samples = backupSession.samples.map { it.copy(sessionId = newId) }
                            if (samples.isNotEmpty()) db.sampleDao().insertAll(samples)
                            val usages = backupSession.usages.map { it.copy(sessionId = newId) }
                            if (usages.isNotEmpty()) db.appUsageDao().insertAll(usages)
                            added++
                        }
                        reader.endArray()
                    }
                    else -> reader.skipValue()
                }
            }
            reader.endObject()
            RestoreResult(added, skipped)
        }
    }

    private fun readSession(reader: JsonReader): BackupSession {
        var session = Session(startTime = 0L, endTime = null, startCapacity = 0, endCapacity = null, startTempC = 0f)
        val samples = mutableListOf<Sample>()
        val usages = mutableListOf<AppUsage>()
        reader.beginObject()
        while (reader.hasNext()) {
            when (reader.nextName()) {
                "startTime" -> session = session.copy(startTime = reader.nextLong())
                "endTime" -> session = session.copy(endTime = readNullableLong(reader))
                "startCapacity" -> session = session.copy(startCapacity = reader.nextInt())
                "endCapacity" -> session = session.copy(endCapacity = readNullableInt(reader))
                "startTempC" -> session = session.copy(startTempC = reader.nextDouble().toFloat())
                "charging" -> session = session.copy(charging = reader.nextBoolean())
                "fullChargeDurationMs" ->
                    session = session.copy(fullChargeDurationMs = readNullableLong(reader))
                "samples" -> {
                    reader.beginArray()
                    while (reader.hasNext()) samples.add(readSample(reader))
                    reader.endArray()
                }
                "appUsage" -> {
                    reader.beginArray()
                    while (reader.hasNext()) usages.add(readUsage(reader))
                    reader.endArray()
                }
                else -> reader.skipValue()
            }
        }
        reader.endObject()
        return BackupSession(session, samples, usages)
    }

    private fun readSample(reader: JsonReader): Sample {
        var sample = Sample(
            sessionId = 0L,
            timestamp = 0L,
            voltageMv = 0,
            currentMa = 0,
            powerMw = 0,
            tempC = 0f,
            capacity = 0,
            charging = false,
            screenOn = false
        )
        reader.beginObject()
        while (reader.hasNext()) {
            when (reader.nextName()) {
                "timestamp" -> sample = sample.copy(timestamp = reader.nextLong())
                "intervalMs" -> sample = sample.copy(intervalMs = reader.nextLong())
                "voltageMv" -> sample = sample.copy(voltageMv = reader.nextInt())
                "currentMa" -> sample = sample.copy(currentMa = reader.nextInt())
                "powerMw" -> sample = sample.copy(powerMw = reader.nextInt())
                "tempC" -> sample = sample.copy(tempC = reader.nextDouble().toFloat())
                "capacity" -> sample = sample.copy(capacity = reader.nextInt())
                "charging" -> sample = sample.copy(charging = reader.nextBoolean())
                "screenOn" -> sample = sample.copy(screenOn = reader.nextBoolean())
                else -> reader.skipValue()
            }
        }
        reader.endObject()
        return sample
    }

    private fun readUsage(reader: JsonReader): AppUsage {
        var packageName = ""
        var seconds = 0L
        var mah = 0f
        var bgMah = 0f
        var bgSeconds = 0L
        reader.beginObject()
        while (reader.hasNext()) {
            when (reader.nextName()) {
                "packageName" -> packageName = reader.nextString()
                "seconds" -> seconds = reader.nextLong()
                "mah" -> mah = reader.nextDouble().toFloat()
                "bgMah" -> bgMah = reader.nextDouble().toFloat()
                "bgSeconds" -> bgSeconds = reader.nextLong()
                else -> reader.skipValue()
            }
        }
        reader.endObject()
        return AppUsage(
            sessionId = 0L,
            packageName = packageName,
            seconds = seconds,
            mah = mah,
            bgMah = bgMah,
            bgSeconds = bgSeconds
        )
    }

    private fun readNullableLong(reader: JsonReader): Long? {
        return if (reader.peek() == JsonToken.NULL) {
            reader.nextNull()
            null
        } else {
            reader.nextLong()
        }
    }

    private fun readNullableInt(reader: JsonReader): Int? {
        return if (reader.peek() == JsonToken.NULL) {
            reader.nextNull()
            null
        } else {
            reader.nextInt()
        }
    }
}
