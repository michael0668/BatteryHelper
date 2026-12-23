package com.michael.chargecurve.sync

import android.content.Context
import com.michael.chargecurve.data.ChargeDatabase
import com.michael.chargecurve.data.SettingsPrefs
import com.michael.chargecurve.data.WebDavConfig
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** WebDAV 历史备份统一入口：手动与自动备份共用，串行执行避免并发上传 */
object WebDavBackupManager {

    private val backupMutex = Mutex()

    suspend fun performBackup(context: Context, config: WebDavConfig): HistoryBackup.BackupResult {
        return backupMutex.withLock {
            val appContext = context.applicationContext
            val backup = HistoryBackup.export(ChargeDatabase.get(appContext))
            WebDavClient(config).upload(config.storagePath, HistoryBackup.FILE_NAME, backup.bytes)
            val now = System.currentTimeMillis()
            SettingsPrefs.setWebDavLastBackupTime(appContext, now)
            SettingsPrefs.setWebDavLastAttemptTime(appContext, now)
            backup
        }
    }

    /** 供后台服务定时调用：按配置频率判断是否到期，失败静默等待下一个周期 */
    suspend fun autoBackupIfDue(context: Context, sessionEnded: Boolean = false) {
        val appContext = context.applicationContext
        val frequency = SettingsPrefs.getWebDavBackupFrequency(appContext)
        if (frequency == SettingsPrefs.WEBDAV_FREQ_MANUAL) return
        val now = System.currentTimeMillis()
        if (frequency == SettingsPrefs.WEBDAV_FREQ_SESSION_END) {
            if (!sessionEnded) return
        } else {
            val last = maxOf(
                SettingsPrefs.getWebDavLastBackupTime(appContext),
                SettingsPrefs.getWebDavLastAttemptTime(appContext)
            )
            if (last > 0L && now - last < frequency) return
            SettingsPrefs.setWebDavLastAttemptTime(appContext, now)
        }
        val config = SettingsPrefs.getWebDavConfig(appContext)
        if (!isConfigReady(config)) return
        try {
            performBackup(appContext, config)
        } catch (_: Exception) {
        }
    }

    fun isConfigReady(config: WebDavConfig): Boolean {
        return config.url.trim().startsWith("https://") &&
            config.username.isNotBlank() &&
            config.password.isNotBlank()
    }
}
