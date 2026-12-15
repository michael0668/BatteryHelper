package com.michael.chargecurve.battery

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import androidx.core.content.ContextCompat
import com.michael.chargecurve.data.SettingsPrefs
import kotlin.math.abs

/**
 * 一次采样的电池读数。电流为绝对值，功率带符号（充电为正、放电为负）。
 */
data class BatteryReading(
    val voltageMv: Int,
    val currentMa: Int,
    val powerMw: Int,
    val tempC: Float,
    val capacity: Int,
    /** 系统电池状态是否为充电中（status=Charging/Full） */
    val charging: Boolean,
    val chargeFullMah: Int,
    /** 设计容量（mAh，出厂值），0 表示未知 */
    val chargeFullDesignMah: Int = 0,
    /** 充电器是否已连接（usb/wireless/ac online=1，含达到充电上限停止充电的情况） */
    val plugged: Boolean,
    /** 电池循环次数，不支持时为 null */
    val cycleCount: Int? = null
)

/**
 * 电池数据读取工具：
 * 1. 优先通过 su（KernelSU / Magisk）读取 sysfs 节点（数据最全、单位可控）；
 * 2. 无 root 或 root 读取失败时，回退到系统 BatteryManager / 粘性电池广播（免 root）。
 */
object BatteryReader {

    private const val BATTERY_DIR = "/sys/class/power_supply/battery/"

    private var appContext: Context? = null

    /** root 是否可用：null 尚未检测，true 可用，false 不可用（后续直接走 BatteryManager） */
    private var rootAvailable: Boolean? = null

    /** 在 Service 启动时初始化，供 BatteryManager 回退使用 */
    fun init(context: Context) {
        appContext = context.applicationContext
    }

    /** 读取一次电池数据，失败返回 null */
    fun read(): BatteryReading? {
        var reading: BatteryReading? = null
        if (rootAvailable != false) {
            reading = readRoot()
            if (reading != null) {
                if (rootAvailable == null) rootAvailable = true
            } else if (rootAvailable == null) {
                // 首次尝试 root 失败则标记不可用，后续直接走 BatteryManager
                rootAvailable = false
            }
        }
        if (reading == null) {
            reading = readFromBatteryManager()
        }
        if (reading == null) return null

        // 双芯电池：系统通常只报告单芯电流，按设置把电流/功率放大 2 倍
        val dualCell = appContext?.let { SettingsPrefs.isDualCell(it) } == true
        return if (dualCell) {
            reading.copy(currentMa = reading.currentMa * 2, powerMw = reading.powerMw * 2)
        } else {
            reading
        }
    }

    /** 通过 root 用 shell 内置 read 读取 sysfs 节点（避免每次采样 fork cat 进程） */
    private fun readRoot(): BatteryReading? {
        val d = BATTERY_DIR
        val cmd = "read a < ${d}current_now; read b < ${d}voltage_now; read c < ${d}temp; " +
            "read e < ${d}capacity; read f < ${d}status; read g < ${d}charge_full; " +
            "read h < /sys/class/power_supply/usb/online; " +
            "read i < /sys/class/power_supply/wireless/online; " +
            "read j < /sys/class/power_supply/ac/online; " +
            "read k < ${d}cycle_count; read l < ${d}charge_full_design; " +
            "[ -n \"\$h\" ] || h=0; [ -n \"\$i\" ] || i=0; [ -n \"\$j\" ] || j=0; " +
            "[ -n \"\$k\" ] || k=-1; [ -n \"\$l\" ] || l=-1; " +
            "printf '%s\\n%s\\n%s\\n%s\\n%s\\n%s\\n%s\\n%s\\n%s\\n%s\\n%s\\n' \"\$a\" \"\$b\" \"\$c\" \"\$e\" \"\$f\" \"\$g\" \"\$h\" \"\$i\" \"\$j\" \"\$k\" \"\$l\""
        val raw = runRoot(cmd) ?: return null

        val lines = raw.trim().lines().map { it.trim() }.filter { it.isNotEmpty() }
        if (lines.size < 11) return null

        val currentRaw = lines[0].toLongOrNull() ?: return null
        val voltageRaw = lines[1].toLongOrNull() ?: return null
        val tempRaw = lines[2].toLongOrNull() ?: return null
        val capacity = lines[3].toIntOrNull() ?: return null
        val status = lines[4]
        val chargeFullRaw = lines[5].toLongOrNull() ?: return null
        // 充电器已连接：任一供电节点 online=1（达到充电上限停止充电时 status 为 Discharging 但 online 仍为 1）
        val plugged = lines[6] == "1" || lines[7] == "1" || lines[8] == "1"
        // 电池循环次数（部分机型无此节点）
        val cycleCount = lines[9].toIntOrNull()?.takeIf { it >= 0 }
        val designRaw = lines[10].toLongOrNull() ?: -1L

        // 单位自适应：不同厂商节点单位不一致
        // 电压：>100000 视为 µV，换算为 mV
        val voltageMv = if (voltageRaw > 100_000) (voltageRaw / 1000).toInt() else voltageRaw.toInt()
        // 电流：>50000 视为 µA，换算为 mA；本 OPPO 平台直接是 mA
        val currentMa = if (abs(currentRaw) > 50_000) (abs(currentRaw) / 1000).toInt() else abs(currentRaw).toInt()
        // 温度：>1000 为 0.001℃、>200 为 0.1℃、否则已是 ℃
        val tempC = when {
            abs(tempRaw) > 1000 -> tempRaw / 1000f
            abs(tempRaw) > 200 -> tempRaw / 10f
            else -> tempRaw.toFloat()
        }

        val charging = status.equals("Charging", ignoreCase = true) ||
            status.equals("Full", ignoreCase = true)
        val rawPower = voltageMv * currentMa / 1000
        val powerMw = if (charging) rawPower else -rawPower
        // 满容量：µAh 换算为 mAh
        val chargeFullMah = if (chargeFullRaw > 1_000_000) (chargeFullRaw / 1000).toInt() else chargeFullRaw.toInt()
        // 设计容量（出厂值）：µAh 换算为 mAh
        val chargeFullDesignMah = when {
            designRaw > 1_000_000 -> (designRaw / 1000).toInt()
            designRaw > 0 -> designRaw.toInt()
            else -> 0
        }

        return BatteryReading(
            voltageMv = voltageMv,
            currentMa = currentMa,
            powerMw = powerMw,
            tempC = tempC,
            capacity = capacity,
            charging = charging,
            chargeFullMah = chargeFullMah,
            chargeFullDesignMah = chargeFullDesignMah,
            plugged = plugged,
            cycleCount = cycleCount
        )
    }

    /** 免 root 回退：通过系统 BatteryManager 与粘性电池广播读取 */
    private fun readFromBatteryManager(): BatteryReading? {
        val ctx = appContext ?: return null
        val bm = ctx.getSystemService(Context.BATTERY_SERVICE) as? BatteryManager ?: return null

        val batteryIntent = ContextCompat.registerReceiver(
            ctx, null, IntentFilter(Intent.ACTION_BATTERY_CHANGED), ContextCompat.RECEIVER_NOT_EXPORTED
        )

        // 电流：微安（文档定义充电为正、放电为负），取绝对值后按 mA 换算
        var currentRaw = bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW).toLong()
        if (currentRaw == Int.MIN_VALUE.toLong()) currentRaw = 0
        if (currentRaw == 0L) {
            // 个别设备 getIntProperty 不可用，尝试从粘性广播的 current_now 读取
            val extra = batteryIntent?.getIntExtra("current_now", Int.MIN_VALUE) ?: Int.MIN_VALUE
            if (extra != Int.MIN_VALUE) currentRaw = extra.toLong()
        }
        val currentMa = if (abs(currentRaw) > 50_000) (abs(currentRaw) / 1000).toInt() else abs(currentRaw).toInt()

        // 电压（mV）、温度（0.1℃）来自粘性电池广播
        val voltageMv = batteryIntent?.getIntExtra(BatteryManager.EXTRA_VOLTAGE, 0) ?: 0
        val tempRaw = batteryIntent?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) ?: 0
        val tempC = tempRaw / 10f

        // 电量百分比
        var capacity = bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
        if (capacity < 0 || capacity > 100) {
            val level = batteryIntent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
            val scale = batteryIntent?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
            capacity = if (level >= 0 && scale > 0) level * 100 / scale else 0
        }

        // 充电状态与充电器连接
        val status = batteryIntent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
        val charging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
            status == BatteryManager.BATTERY_STATUS_FULL
        val pluggedExtra = batteryIntent?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0
        val plugged = pluggedExtra != 0
        // 电池循环次数（Android 14+ 粘性广播提供，部分机型不支持）
        val cycleCount = batteryIntent?.getIntExtra(BatteryManager.EXTRA_CYCLE_COUNT, -1)?.takeIf { it >= 0 }

        val rawPower = voltageMv * currentMa / 1000
        val powerMw = if (charging) rawPower else -rawPower

        // 满容量估算：剩余电荷量（µAh）/ 电量百分比
        val chargeCounter = bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CHARGE_COUNTER)
        val chargeFullMah = if (chargeCounter > 0 && capacity > 0) {
            (chargeCounter.toLong() * 100 / 1000 / capacity).toInt()
        } else {
            0
        }

        return BatteryReading(
            voltageMv = voltageMv,
            currentMa = currentMa,
            powerMw = powerMw,
            tempC = tempC,
            capacity = capacity,
            charging = charging,
            chargeFullMah = chargeFullMah,
            plugged = plugged,
            cycleCount = cycleCount
        )
    }

    /** 检测是否具备 root 能力 */
    fun hasRoot(): Boolean {
        val out = runRoot("id") ?: return false
        return out.contains("uid=0")
    }

    private fun runRoot(cmd: String): String? = RootShell.exec(cmd)
}
