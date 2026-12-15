package com.michael.chargecurve.battery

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
    /** 充电器是否已连接（usb/wireless/ac online=1，含达到充电上限停止充电的情况） */
    val plugged: Boolean
)

/**
 * 通过 su（KernelSU / Magisk）读取电池 sysfs 节点的工具。
 * 一次 su -c 读取全部节点，减少进程开销。
 */
object BatteryReader {

    private const val BATTERY_DIR = "/sys/class/power_supply/battery/"

    /** 读取一次电池数据，失败返回 null */
    fun read(): BatteryReading? {
        // 用 shell 内置 read 读取节点，避免每次采样 fork cat 进程
        val d = BATTERY_DIR
        val cmd = "read a < ${d}current_now; read b < ${d}voltage_now; read c < ${d}temp; " +
            "read e < ${d}capacity; read f < ${d}status; read g < ${d}charge_full; " +
            "read h < /sys/class/power_supply/usb/online; " +
            "read i < /sys/class/power_supply/wireless/online; " +
            "read j < /sys/class/power_supply/ac/online; " +
            "[ -n \"\$h\" ] || h=0; [ -n \"\$i\" ] || i=0; [ -n \"\$j\" ] || j=0; " +
            "printf '%s\\n%s\\n%s\\n%s\\n%s\\n%s\\n%s\\n%s\\n%s\\n' \"\$a\" \"\$b\" \"\$c\" \"\$e\" \"\$f\" \"\$g\" \"\$h\" \"\$i\" \"\$j\""
        val raw = runRoot(cmd) ?: return null

        val lines = raw.trim().lines().map { it.trim() }.filter { it.isNotEmpty() }
        if (lines.size < 9) return null

        val currentRaw = lines[0].toLongOrNull() ?: return null
        val voltageRaw = lines[1].toLongOrNull() ?: return null
        val tempRaw = lines[2].toLongOrNull() ?: return null
        val capacity = lines[3].toIntOrNull() ?: return null
        val status = lines[4]
        val chargeFullRaw = lines[5].toLongOrNull() ?: return null
        // 充电器已连接：任一供电节点 online=1（达到充电上限停止充电时 status 为 Discharging 但 online 仍为 1）
        val plugged = lines[6] == "1" || lines[7] == "1" || lines[8] == "1"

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

        return BatteryReading(
            voltageMv = voltageMv,
            currentMa = currentMa,
            powerMw = powerMw,
            tempC = tempC,
            capacity = capacity,
            charging = charging,
            chargeFullMah = chargeFullMah,
            plugged = plugged
        )
    }

    /** 检测是否具备 root 能力 */
    fun hasRoot(): Boolean {
        val out = runRoot("id") ?: return false
        return out.contains("uid=0")
    }

    private fun runRoot(cmd: String): String? = RootShell.exec(cmd)
}
