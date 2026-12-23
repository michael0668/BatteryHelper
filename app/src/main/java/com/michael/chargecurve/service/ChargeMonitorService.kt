package com.michael.chargecurve.service

import android.app.KeyguardManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.michael.chargecurve.R
import com.michael.chargecurve.battery.BatteryReader
import com.michael.chargecurve.battery.BatteryReading
import com.michael.chargecurve.battery.BatteryStatsReader
import com.michael.chargecurve.data.AppUsage
import com.michael.chargecurve.data.AppUsageStat
import com.michael.chargecurve.data.ChargeDatabase
import com.michael.chargecurve.data.Sample
import com.michael.chargecurve.data.Session
import com.michael.chargecurve.data.SettingsPrefs
import com.michael.chargecurve.sync.WebDavBackupManager
import com.michael.chargecurve.ui.LockScreenDisplayActivity
import com.michael.chargecurve.ui.MainActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import java.util.Locale

/** 供电状态：充电中 / 已插电未充电（如达到充电上限停止充电） / 放电中 */
enum class PowerMode { CHARGING, PLUGGED_IDLE, DISCHARGING }

/**
 * 前台采集服务。以固定间隔通过 root 读取电池数据，写入数据库，
 * 并通过 companion 的 StateFlow 向界面暴露实时数据。
 */
class ChargeMonitorService : Service() {

    companion object {
        private const val CHANNEL_ID = "charge_monitor"
        private const val NOTIFICATION_ID = 1

        /** 采样间隔（亮屏） */
        const val SAMPLE_INTERVAL_MS = 1000L

        /** 采样间隔（息屏，降低频率省电） */
        const val SCREEN_OFF_INTERVAL_MS = 5000L

        /** 单次采样计入统计的最大时长（避免休眠很久后一次性计入过多） */
        private const val MAX_SAMPLE_DT_MS = 5 * 60 * 1000L

        /** 通知刷新与前台应用采集的节流间隔 */
        private const val THROTTLE_INTERVAL_MS = 10_000L

        /** 后台应用耗电（系统 BatteryStats）采集间隔 */
        private const val BATTERY_STATS_INTERVAL_MS = 60_000L

        /** 内存缓冲保留的采样点数（1 小时 @1s） */
        const val BUFFER_SIZE = 3600

        private val _isRunning = MutableStateFlow(false)
        val isRunning: StateFlow<Boolean> = _isRunning

        private val _isCharging = MutableStateFlow(false)
        val isCharging: StateFlow<Boolean> = _isCharging

        /** 充电器是否已连接（含达到充电上限停止充电的情况） */
        private val _isPlugged = MutableStateFlow(false)
        val isPlugged: StateFlow<Boolean> = _isPlugged

        private val _chargeReading = MutableStateFlow<BatteryReading?>(null)
        val chargeReading: StateFlow<BatteryReading?> = _chargeReading

        private val _dischargeReading = MutableStateFlow<BatteryReading?>(null)
        val dischargeReading: StateFlow<BatteryReading?> = _dischargeReading

        private val _chargeBuffer = MutableStateFlow<List<Sample>>(emptyList())
        val chargeBuffer: StateFlow<List<Sample>> = _chargeBuffer

        private val _dischargeBuffer = MutableStateFlow<List<Sample>>(emptyList())
        val dischargeBuffer: StateFlow<List<Sample>> = _dischargeBuffer

        private val _currentSession = MutableStateFlow<Session?>(null)
        val currentSession: StateFlow<Session?> = _currentSession

        private val _dischargeStats = MutableStateFlow(DischargeStats())
        val dischargeStats: StateFlow<DischargeStats> = _dischargeStats

        private val _chargeStats = MutableStateFlow(ChargeStats())
        val chargeStats: StateFlow<ChargeStats> = _chargeStats

        private val _appUsage = MutableStateFlow<Map<String, AppUsageStat>>(emptyMap())
        val appUsage: StateFlow<Map<String, AppUsageStat>> = _appUsage

        fun start(context: Context) {
            val intent = Intent(context, ChargeMonitorService::class.java)
            ContextCompat.startForegroundService(context, intent)
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, ChargeMonitorService::class.java))
        }
    }

    private val db by lazy { ChargeDatabase.get(this) }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val powerManager by lazy { getSystemService(PowerManager::class.java) }
    private val usageStatsManager by lazy { getSystemService(UsageStatsManager::class.java) }
    private var activeSessionId: Long? = null
    private var previousMode: PowerMode? = null
    private var lastSampleTime = 0L
    private var lastThrottleTime = 0L
    private val appUsageStats = mutableMapOf<String, AppUsageStat>()
    // 前台应用事件追踪状态（UsageStats 事件精确计时）
    private var fgPkg: String? = null
    private var fgStartTime = 0L
    private var fgLastQueryTime = 0L
    private val pendingAppMs = mutableMapOf<String, Long>()
    // 后台应用耗电追踪状态（BatteryStats 按 UID 估算，取相邻快照差值）
    private var backgroundStatsBaseline: Map<Int, BatteryStatsReader.UidStats>? = null
    private var backgroundStatsBaselineTime = 0L
    private var backgroundStatsBaselineOffMs = 0L
    private var lastBackgroundStatsTime = 0L
    private val fgMahSinceBaseline = mutableMapOf<String, Float>()
    private val pendingBgMs = mutableMapOf<String, Long>()
    private val uidPackageCache = mutableMapOf<Int, String>()
    private var screenReceiverRegistered = false

    /** 监听亮灭屏与解锁，按设置触发/收起锁屏显示 */
    private val screenStateReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                Intent.ACTION_SCREEN_OFF -> onScreenOff()
                Intent.ACTION_SCREEN_ON -> onScreenOn()
                Intent.ACTION_USER_PRESENT -> LockScreenDisplayActivity.suppressScreenOff = false
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        BatteryReader.init(this)
        startForegroundCompat()
        val screenFilter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_USER_PRESENT)
        }
        ContextCompat.registerReceiver(
            this, screenStateReceiver, screenFilter, ContextCompat.RECEIVER_NOT_EXPORTED
        )
        screenReceiverRegistered = true
        _isRunning.value = true
        scope.launch {
            // 清理上次异常退出遗留的进行中会话，并补全历史遗留的空结束电量
            db.sessionDao().closeActiveSessions(System.currentTimeMillis())
            db.sessionDao().repairEndCapacity()
            db.sessionDao().fixSessionTypes()
            // 恢复上一次充电的统计（重启后也能显示上次充电数据）
            db.sampleDao().getLastChargeStats()?.let { last ->
                if (_chargeStats.value.startTime == 0L) {
                    _chargeStats.value = ChargeStats(
                        screenOnMah = last.screenOnMah,
                        screenOffMah = last.screenOffMah,
                        screenOnMs = last.screenOnSec * 1000,
                        screenOffMs = last.screenOffSec * 1000,
                        startTime = last.startTime
                    )
                }
            }
            startSampling()
        }
        // 定时 WebDAV 自动备份检查（频率为手动或每次会话结束时直接跳过）
        scope.launch {
            while (isActive) {
                try {
                    WebDavBackupManager.autoBackupIfDue(this@ChargeMonitorService)
                } catch (_: Exception) {
                }
                delay(60_000L)
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int = START_STICKY

    override fun onDestroy() {
        if (screenReceiverRegistered) {
            try {
                unregisterReceiver(screenStateReceiver)
            } catch (_: Exception) {
            }
            screenReceiverRegistered = false
        }
        _isRunning.value = false
        scope.cancel()
        // 结束进行中的会话（同步落库，避免数据丢失）
        runBlocking(Dispatchers.IO) { finishActiveSession() }
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun startSampling() {
        scope.launch {
            while (isActive) {
                val reading = BatteryReader.read()
                if (reading != null) {
                    handleReading(reading)
                }
                // 采样频率从设置读取（亮屏/息屏可分别配置）
                val interval = if (powerManager.isInteractive) {
                    SettingsPrefs.getScreenOnInterval(this@ChargeMonitorService)
                } else {
                    SettingsPrefs.getScreenOffInterval(this@ChargeMonitorService)
                }
                delay(interval)
            }
        }
    }

    private suspend fun handleReading(reading: BatteryReading) {
        val now = System.currentTimeMillis()
        val mode = when {
            reading.charging -> PowerMode.CHARGING
            reading.plugged -> PowerMode.PLUGGED_IDLE
            else -> PowerMode.DISCHARGING
        }

        // 更新对应状态的实时读数与充电/插电状态
        _isCharging.value = reading.charging
        _isPlugged.value = reading.plugged
        if (reading.charging) _chargeReading.value = reading
        else _dischargeReading.value = reading

        // 状态切换：结束旧会话并按新状态重置统计
        if (previousMode != mode) {
            if (previousMode == PowerMode.CHARGING || previousMode == PowerMode.DISCHARGING) {
                // 充电中→已插电未充电（达到上限/停止充电）时记录充满耗时
                finishActiveSession(
                    markFullCharge = previousMode == PowerMode.CHARGING && mode == PowerMode.PLUGGED_IDLE
                )
                // 若配置了“每次会话结束”备份，在新会话开始前异步触发
                scope.launch {
                    try {
                        WebDavBackupManager.autoBackupIfDue(
                            this@ChargeMonitorService,
                            sessionEnded = true
                        )
                    } catch (_: Exception) {
                    }
                }
            }
            when (mode) {
                PowerMode.CHARGING -> {
                    // 新充电段开始（含服务重启后正在充电），统计从零开始
                    _chargeBuffer.value = emptyList()
                    _chargeStats.value = ChargeStats(startTime = now)
                }
                PowerMode.DISCHARGING -> {
                    _dischargeBuffer.value = emptyList()
                    _dischargeStats.value = DischargeStats()
                    appUsageStats.clear()
                    _appUsage.value = emptyMap()
                    resetBackgroundTracking()
                }
                PowerMode.PLUGGED_IDLE -> Unit
            }
            // 模式切换：重置前台应用追踪（记录当前前台应用，从此刻开始计时）
            resetForegroundTracking(now)
            // 新状态首条采样用采样间隔作为时长
            lastSampleTime = 0L
        }
        previousMode = mode

        // 息屏期间电量/充电状态满足条件时触发锁屏显示（如息屏后插上充电器）
        maybeShowLockScreenDisplay()

        // 已插电·未充电（如达到充电上限）：不计入放电记录，不写采样，仅刷新通知
        if (mode == PowerMode.PLUGGED_IDLE) {
            lastSampleTime = now
            updateNotificationThrottled(reading, now)
            return
        }

        // 会话管理：充电、放电各为独立会话段
        if (activeSessionId == null) {
            val session = Session(
                startTime = now,
                endTime = null,
                startCapacity = reading.capacity,
                endCapacity = null,
                startTempC = reading.tempC,
                charging = reading.charging
            )
            activeSessionId = db.sessionDao().insert(session)
            _currentSession.value = session.copy(id = activeSessionId!!)
        }

        val sessionId = activeSessionId ?: return

        val screenOn = powerManager.isInteractive
        // 本次采样代表的时长：距上次采样的时间差；首次采样用当前采样间隔
        val sampleInterval = if (screenOn) {
            SettingsPrefs.getScreenOnInterval(this)
        } else {
            SettingsPrefs.getScreenOffInterval(this)
        }
        val dtMs = if (lastSampleTime == 0L) sampleInterval else (now - lastSampleTime).coerceIn(0L, MAX_SAMPLE_DT_MS)
        lastSampleTime = now
        val sample = Sample(
            sessionId = sessionId,
            timestamp = now,
            intervalMs = dtMs,
            voltageMv = reading.voltageMv,
            currentMa = reading.currentMa,
            powerMw = reading.powerMw,
            tempC = reading.tempC,
            capacity = reading.capacity,
            charging = reading.charging,
            screenOn = screenOn
        )
        db.sampleDao().insert(sample)

        // 按充电/放电分别维护曲线缓冲与统计
        if (reading.charging) {
            // 兜底：startTime 未设置时按已充时长反推开始时间
            if (_chargeStats.value.startTime == 0L) {
                val elapsed = _chargeStats.value.screenOnMs + _chargeStats.value.screenOffMs
                _chargeStats.value = _chargeStats.value.copy(startTime = now - elapsed)
            }
            // 充到 100% 时记录充满耗时（首次，至少经过 1 秒）
            val currentSession = _currentSession.value
            if (currentSession != null &&
                currentSession.charging &&
                currentSession.fullChargeDurationMs == null &&
                now - currentSession.startTime >= 1000 &&
                reading.capacity >= 100
            ) {
                val updated = currentSession.copy(fullChargeDurationMs = now - currentSession.startTime)
                _currentSession.value = updated
                db.sessionDao().update(updated)
            }
            _chargeBuffer.value = (_chargeBuffer.value + sample).takeLast(BUFFER_SIZE)
            updateChargeStats(reading, screenOn, dtMs)
        } else {
            _dischargeBuffer.value = (_dischargeBuffer.value + sample).takeLast(BUFFER_SIZE)
            updateDischargeStats(reading, screenOn, dtMs)
        }

        updateNotificationThrottled(reading, now)
    }

    /** 节流任务：每 10 秒刷新通知栏、采集前台应用（仅放电中采集，按真实时间计算） */
    private suspend fun updateNotificationThrottled(reading: BatteryReading, now: Long) {
        if (lastThrottleTime == 0L) lastThrottleTime = now
        if (now - lastThrottleTime >= THROTTLE_INTERVAL_MS) {
            lastThrottleTime = now
            if (!reading.charging && !reading.plugged) {
                trackForegroundUsage(now)
                trackBackgroundUsage(now)
            }
            updateNotification(reading)
        }
    }

    /** 当前配置与状态是否允许显示锁屏界面 */
    private fun shouldShowLockScreenDisplay(): Boolean {
        val trigger = SettingsPrefs.getLockDisplayTrigger(this)
        if (trigger == SettingsPrefs.LOCK_DISPLAY_TRIGGER_OFF) return false
        if (SettingsPrefs.getLockDisplayItems(this).isEmpty()) return false
        return when (trigger) {
            SettingsPrefs.LOCK_DISPLAY_TRIGGER_SCREEN_OFF -> true
            SettingsPrefs.LOCK_DISPLAY_TRIGGER_CHARGING -> _isCharging.value || _isPlugged.value
            else -> false
        }
    }

    /** 正常灭屏：满足条件则点亮屏幕并显示锁屏数据区域 */
    private fun onScreenOff() {
        if (!shouldShowLockScreenDisplay()) return
        // 锁屏显示界面正在显示时被电源键熄灭：记录抑制标记，不再立即唤醒
        if (LockScreenDisplayActivity.isShowing || LockScreenDisplayActivity.suppressScreenOff) {
            LockScreenDisplayActivity.suppressScreenOff = true
            return
        }
        LockScreenDisplayActivity.start(this, wake = true)
    }

    /** 亮屏且仍在锁屏时显示数据区域（不额外唤醒、不保持常亮） */
    private fun onScreenOn() {
        LockScreenDisplayActivity.suppressScreenOff = false
        if (!shouldShowLockScreenDisplay() || LockScreenDisplayActivity.isShowing) return
        val km = getSystemService(KeyguardManager::class.java)
        if (km != null && km.isKeyguardLocked) {
            LockScreenDisplayActivity.start(this, wake = false)
        }
    }

    /** 服务采样时补充触发（如息屏后插上充电器、启动服务时已息屏） */
    private fun maybeShowLockScreenDisplay() {
        if (powerManager.isInteractive) return
        if (!shouldShowLockScreenDisplay()) return
        if (LockScreenDisplayActivity.isShowing || LockScreenDisplayActivity.suppressScreenOff) return
        LockScreenDisplayActivity.start(this, wake = true)
    }

    /** 点击通知跳转回主界面 */
    private fun contentPendingIntent(): PendingIntent {
        val intent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        return PendingIntent.getActivity(
            this, 0, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    /** 更新前台通知，实时显示电量、功率、电流、温度 */
    private fun updateNotification(reading: BatteryReading) {
        val nm = getSystemService(NotificationManager::class.java)
        val title = when {
            reading.charging -> "充电中 ${reading.capacity}%"
            reading.plugged -> "已插电·未充电 ${reading.capacity}%"
            else -> "放电中 ${reading.capacity}%"
        }
        val text = String.format(
            Locale.US, "功率 %.1fW · 电流 %dmA · 温度 %.1f℃",
            reading.powerMw / 1000f, reading.currentMa, reading.tempC
        )
        val notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle(title)
            .setContentText(text)
            .setSmallIcon(R.drawable.ic_launcher)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(contentPendingIntent())
            .build()
        nm.notify(NOTIFICATION_ID, notification)
    }

    /** 重置并初始化前台应用追踪：用最近 5 分钟事件确定当前前台应用，从 [now] 开始计时 */
    private fun resetForegroundTracking(now: Long) {
        pendingAppMs.clear()
        fgPkg = null
        fgStartTime = now
        fgLastQueryTime = now
        try {
            val events = usageStatsManager.queryEvents(now - 5 * 60_000L, now)
            val e = UsageEvents.Event()
            var lastPkg: String? = null
            var active = false
            while (events.hasNextEvent()) {
                events.getNextEvent(e)
                when (e.eventType) {
                    UsageEvents.Event.MOVE_TO_FOREGROUND -> {
                        lastPkg = e.packageName
                        active = true
                    }
                    UsageEvents.Event.MOVE_TO_BACKGROUND -> {
                        if (e.packageName == lastPkg) active = false
                    }
                }
            }
            if (active) fgPkg = lastPkg
        } catch (_: Exception) {
        }
    }

    /**
     * 用 UsageStatsManager 的 MOVE_TO_FOREGROUND / MOVE_TO_BACKGROUND 事件精确累计
     * [fgLastQueryTime, now] 区间内每个应用的前台时长，并持久化到当前会话。
     */
    private suspend fun trackForegroundUsage(now: Long) {
        if (fgLastQueryTime == 0L) {
            resetForegroundTracking(now)
            return
        }
        val deltas = mutableMapOf<String, Long>()
        val intervals = mutableListOf<Triple<String, Long, Long>>()
        fun addInterval(pkg: String, start: Long, end: Long) {
            if (end > start) {
                deltas[pkg] = (deltas[pkg] ?: 0L) + (end - start)
                intervals.add(Triple(pkg, start, end))
            }
        }
        try {
            val events = usageStatsManager.queryEvents(fgLastQueryTime, now)
            val e = UsageEvents.Event()
            while (events.hasNextEvent()) {
                events.getNextEvent(e)
                val ts = e.timeStamp.coerceIn(fgLastQueryTime, now)
                when (e.eventType) {
                    UsageEvents.Event.MOVE_TO_FOREGROUND -> {
                        val cur = fgPkg
                        if (cur != null) addInterval(cur, fgStartTime, ts)
                        fgPkg = e.packageName
                        fgStartTime = ts
                    }
                    UsageEvents.Event.MOVE_TO_BACKGROUND -> {
                        val cur = fgPkg
                        if (cur != null && cur == e.packageName) {
                            addInterval(cur, fgStartTime, ts)
                            fgPkg = null
                            fgStartTime = ts
                        }
                    }
                }
            }
        } catch (_: Exception) {
        }
        // 区间末尾仍在当前前台应用
        val cur = fgPkg
        if (cur != null && now > fgStartTime) {
            addInterval(cur, fgStartTime, now)
            fgStartTime = now
        }
        fgLastQueryTime = now

        // 用实际放电电流采样归因到各应用前台区间，计算各应用真实放电量
        val mahDeltas = attributeUsageMah(intervals)
        // 记录本段前台放电量，用于从系统 BatteryStats 总耗电中扣除前台部分
        for ((pkg, mah) in mahDeltas) {
            if (mah > 0f) {
                fgMahSinceBaseline[pkg] = (fgMahSinceBaseline[pkg] ?: 0f) + mah
            }
        }

        // 毫秒累计取整到秒，余数保留到下次，避免每次取整丢秒
        for ((pkg, ms) in deltas) {
            val total = (pendingAppMs[pkg] ?: 0L) + ms
            val sec = total / 1000
            pendingAppMs[pkg] = total % 1000
            val mah = mahDeltas[pkg] ?: 0f
            if (sec > 0 || mah > 0f) addAppUsage(pkg, sec, mah)
        }
    }

    /** 将各应用的前台时间区间与当前放电会话的亮屏采样重叠，按实际电流累计 mAh */
    private fun attributeUsageMah(intervals: List<Triple<String, Long, Long>>): Map<String, Float> {
        if (intervals.isEmpty()) return emptyMap()
        val samples = _dischargeBuffer.value
        if (samples.isEmpty()) return emptyMap()
        val result = mutableMapOf<String, Float>()
        for ((pkg, start, end) in intervals) {
            var mah = result[pkg] ?: 0f
            for (s in samples) {
                if (!s.screenOn) continue
                val sEnd = s.timestamp
                val sStart = sEnd - s.intervalMs
                val overlapStart = maxOf(start, sStart)
                val overlapEnd = minOf(end, sEnd)
                if (overlapEnd > overlapStart) {
                    mah += s.currentMa.toFloat() * (overlapEnd - overlapStart) / 3_600_000f
                }
            }
            result[pkg] = mah
        }
        return result
    }

    /** 累加某应用的前台时长与放电量（内存 + 当前会话数据库） */
    private suspend fun addAppUsage(pkg: String, seconds: Long, mah: Float) {
        val old = appUsageStats[pkg] ?: AppUsageStat()
        appUsageStats[pkg] = old.copy(seconds = old.seconds + seconds, mah = old.mah + mah)
        _appUsage.value = appUsageStats.toMap()
        val sid = activeSessionId ?: return
        val updated = db.appUsageDao().addUsage(sid, pkg, seconds, mah, 0L, 0f)
        if (updated == 0) {
            db.appUsageDao().insert(
                AppUsage(sessionId = sid, packageName = pkg, seconds = seconds, mah = mah)
            )
        }
    }

    private fun resetBackgroundTracking() {
        backgroundStatsBaseline = null
        backgroundStatsBaselineTime = 0L
        backgroundStatsBaselineOffMs = 0L
        lastBackgroundStatsTime = 0L
        fgMahSinceBaseline.clear()
        pendingBgMs.clear()
    }

    /**
     * 通过系统 BatteryStats 按 UID 的相邻快照差值补充后台应用耗电与时长。
     * 新版系统直接提供 bg/fgs 状态的耗电与时长；旧版无状态拆分时，
     * 退回用总耗电扣除前台归因再按息屏占比分摊。
     */
    private suspend fun trackBackgroundUsage(now: Long) {
        if (lastBackgroundStatsTime == 0L) {
            // 首次采集只建立基线，从下一次开始计算差值
            backgroundStatsBaseline = BatteryStatsReader.read()
            backgroundStatsBaselineTime = now
            backgroundStatsBaselineOffMs = _dischargeStats.value.screenOffMs
            lastBackgroundStatsTime = now
            fgMahSinceBaseline.clear()
            return
        }
        if (now - lastBackgroundStatsTime < BATTERY_STATS_INTERVAL_MS) return
        val current = BatteryStatsReader.read()
        lastBackgroundStatsTime = now
        if (current == null) return
        val baseline = backgroundStatsBaseline
        backgroundStatsBaseline = current
        if (baseline == null) {
            backgroundStatsBaselineTime = now
            backgroundStatsBaselineOffMs = _dischargeStats.value.screenOffMs
            fgMahSinceBaseline.clear()
            return
        }
        // 旧格式兜底：亮屏期间整机电流已归因给前台应用，后台耗电只从息屏分摊
        val offDeltaMs = (_dischargeStats.value.screenOffMs - backgroundStatsBaselineOffMs)
            .coerceAtLeast(0L)
        val totalMs = (now - backgroundStatsBaselineTime).coerceAtLeast(1L)
        val offRatio = (offDeltaMs.toFloat() / totalMs).coerceIn(0f, 1f)
        backgroundStatsBaselineTime = now
        backgroundStatsBaselineOffMs = _dischargeStats.value.screenOffMs
        val pendingBgMah = mutableMapOf<String, Float>()
        val pendingBgTimeMs = mutableMapOf<String, Long>()
        for ((uid, stats) in current) {
            val prev = baseline[uid] ?: continue
            val pkg = packageForUid(uid) ?: continue
            val curBgMah = stats.backgroundMah
            val prevBgMah = prev.backgroundMah
            if (curBgMah != null && prevBgMah != null) {
                val deltaMah = (curBgMah - prevBgMah).coerceAtLeast(0f)
                val deltaMs = ((stats.backgroundMs ?: 0L) - (prev.backgroundMs ?: 0L))
                    .coerceAtLeast(0L)
                if (deltaMah > 0.01f || deltaMs > 0L) {
                    pendingBgMah[pkg] = (pendingBgMah[pkg] ?: 0f) + deltaMah
                    pendingBgTimeMs[pkg] = (pendingBgTimeMs[pkg] ?: 0L) + deltaMs
                }
            } else {
                val deltaTotal = stats.totalMah - prev.totalMah
                if (deltaTotal <= 0f) continue
                val fgMah = fgMahSinceBaseline[pkg] ?: 0f
                val bgMah = (deltaTotal - fgMah) * offRatio
                if (bgMah > 0.01f) {
                    pendingBgMah[pkg] = (pendingBgMah[pkg] ?: 0f) + bgMah
                }
            }
        }
        fgMahSinceBaseline.clear()
        val pkgs = pendingBgMah.keys + pendingBgTimeMs.keys
        for (pkg in pkgs) {
            addBackgroundUsage(pkg, pendingBgTimeMs[pkg] ?: 0L, pendingBgMah[pkg] ?: 0f)
        }
    }

    /** UID 对应包名（共享 UID 取主包名），缓存查询结果 */
    private fun packageForUid(uid: Int): String? {
        uidPackageCache[uid]?.let { return it }
        return try {
            val pm = packageManager
            val pkg = pm.getNameForUid(uid) ?: pm.getPackagesForUid(uid)?.firstOrNull()
            if (pkg != null) uidPackageCache[uid] = pkg
            pkg
        } catch (_: Exception) {
            null
        }
    }

    /** 累加某应用的后台时长与估算耗电（内存 + 当前会话数据库） */
    private suspend fun addBackgroundUsage(pkg: String, bgMs: Long, mah: Float) {
        if (bgMs <= 0L && mah <= 0f) return
        // 毫秒累计取整到秒，余数保留到下次，避免每次取整丢秒
        val totalMs = (pendingBgMs[pkg] ?: 0L) + bgMs
        val sec = totalMs / 1000
        pendingBgMs[pkg] = totalMs % 1000
        if (sec <= 0L && mah <= 0f) return
        val old = appUsageStats[pkg] ?: AppUsageStat()
        appUsageStats[pkg] = old.copy(
            bgSeconds = old.bgSeconds + sec,
            bgMah = old.bgMah + mah
        )
        _appUsage.value = appUsageStats.toMap()
        val sid = activeSessionId ?: return
        val updated = db.appUsageDao().addUsage(sid, pkg, 0L, 0f, sec, mah)
        if (updated == 0) {
            db.appUsageDao().insert(
                AppUsage(
                    sessionId = sid,
                    packageName = pkg,
                    seconds = 0L,
                    mah = 0f,
                    bgMah = mah,
                    bgSeconds = sec
                )
            )
        }
    }

    /** 累计充电期间屏幕开/关的充入与时长（按采样实际时长 dtMs 加权） */
    private fun updateChargeStats(reading: BatteryReading, screenOn: Boolean, dtMs: Long) {
        val mah = reading.currentMa * dtMs / 3_600_000f
        val stats = _chargeStats.value
        _chargeStats.value = if (screenOn) {
            stats.copy(
                screenOnMah = stats.screenOnMah + mah,
                screenOnMs = stats.screenOnMs + dtMs
            )
        } else {
            stats.copy(
                screenOffMah = stats.screenOffMah + mah,
                screenOffMs = stats.screenOffMs + dtMs
            )
        }
    }

    /** 累计放电期间屏幕开/关的耗电与时长（按采样实际时长 dtMs 加权） */
    private fun updateDischargeStats(reading: BatteryReading, screenOn: Boolean, dtMs: Long) {
        val mah = reading.currentMa * dtMs / 3_600_000f
        val stats = _dischargeStats.value
        _dischargeStats.value = if (screenOn) {
            stats.copy(
                screenOnMah = stats.screenOnMah + mah,
                screenOnMs = stats.screenOnMs + dtMs
            )
        } else {
            stats.copy(
                screenOffMah = stats.screenOffMah + mah,
                screenOffMs = stats.screenOffMs + dtMs
            )
        }
    }

    /**
     * 结束当前会话。
     * @param markFullCharge 是否把结束时刻记为充满耗时（充电中进入"已插电未充电"时）
     */
    private suspend fun finishActiveSession(markFullCharge: Boolean = false) {
        val id = activeSessionId ?: return
        activeSessionId = null
        val session = db.sessionDao().getById(id) ?: return
        val last = db.sampleDao().getLast(id)
        val now = System.currentTimeMillis()
        val fullDuration = if (markFullCharge && session.charging && session.fullChargeDurationMs == null) {
            (now - session.startTime).coerceAtLeast(0)
        } else {
            session.fullChargeDurationMs
        }
        db.sessionDao().update(
            session.copy(
                endTime = now,
                endCapacity = last?.capacity ?: session.startCapacity,
                fullChargeDurationMs = fullDuration
            )
        )
        _currentSession.value = null
    }

    private fun startForegroundCompat() {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, getString(R.string.app_name), NotificationManager.IMPORTANCE_LOW)
        )

        val notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle(getString(R.string.notification_title))
            .setContentText(getString(R.string.notification_text))
            .setSmallIcon(R.drawable.ic_launcher)
            .setOngoing(true)
            .setContentIntent(contentPendingIntent())
            .build()

        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }
}
