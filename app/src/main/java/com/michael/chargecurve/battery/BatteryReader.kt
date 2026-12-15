package com.michael.chargecurve.battery

import java.util.concurrent.TimeUnit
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
    val charging: Boolean,
    val chargeFullMah: Int
)

/**
 * 通过 su（KernelSU / Magisk）读取电池 sysfs 节点的工具。
 * 一次 su -c 读取全部节点，减少进程开销。
 */
object BatteryReader {

    private const val BATTERY_DIR = "/sys/class/power_supply/battery/"

    /** 读取一次电池数据，失败返回 null */
    fun read(): BatteryReading? {
        val raw = runRoot(
            "cat ${BATTERY_DIR}current_now ${BATTERY_DIR}voltage_now " +
                "${BATTERY_DIR}temp ${BATTERY_DIR}capacity ${BATTERY_DIR}status " +
                "${BATTERY_DIR}charge_full"
        ) ?: return null

        val lines = raw.trim().lines().map { it.trim() }.filter { it.isNotEmpty() }
        if (lines.size < 6) return null

        val currentRaw = lines[0].toLongOrNull() ?: return null
        val voltageRaw = lines[1].toLongOrNull() ?: return null
        val tempRaw = lines[2].toLongOrNull() ?: return null
        val capacity = lines[3].toIntOrNull() ?: return null
        val status = lines[4]
        val chargeFullRaw = lines[5].toLongOrNull() ?: return null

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
            chargeFullMah = chargeFullMah
        )
    }

    /** 检测是否具备 root 能力 */
    fun hasRoot(): Boolean {
        val out = runRoot("id") ?: return false
        return out.contains("uid=0")
    }

    private fun runRoot(cmd: String): String? {
        return try {
            val p = ProcessBuilder("su", "-c", cmd).redirectErrorStream(true).start()
            val out = p.inputStream.bufferedReader().readText()
            val finished = p.waitFor(3, TimeUnit.SECONDS)
            if (finished) out else {
                p.destroyForcibly()
                null
            }
        } catch (e: Exception) {
            null
        }
    }
}
