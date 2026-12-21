package com.michael.chargecurve.battery

/**
 * 读取系统 BatteryStats 中按 UID 估算的耗电量（mAh），包含前后台与系统组件归因，
 * 用于补充应用后台耗电统计。
 */
object BatteryStatsReader {

    /** 只输出各 UID 的估算耗电行，避免整份 dumpsys 输出过大（新版本为 UID，旧版本为 Uid） */
    private const val CMD =
        "dumpsys batterystats --charged | grep -E '^ +(UID|Uid) '"

    private const val FIRST_APPLICATION_UID = 10000
    private const val PER_USER_RANGE = 100000

    private val uidLineRegex = Regex(
        """^\s*(?:UID|Uid)\s+([^:\s]+)\s*:\s*([-+]?[0-9]*\.?[0-9]+(?:[eE][-+]?[0-9]+)?)"""
    )
    private val appUidRegex = Regex("""u(\d+)a(\d+)""")

    /** 读取失败时返回 null；成功但尚无任何应用记录时返回空 Map */
    fun readEstimatedPowerMah(): Map<Int, Float>? {
        val out = RootShell.exec(CMD, timeoutMs = 8000) ?: return null
        return parse(out)
    }

    internal fun parse(output: String): Map<Int, Float> {
        val result = mutableMapOf<Int, Float>()
        for (line in output.lineSequence()) {
            val m = uidLineRegex.find(line) ?: continue
            val uid = parseUid(m.groupValues[1]) ?: continue
            if (uid < FIRST_APPLICATION_UID) continue
            val mah = m.groupValues[2].toFloatOrNull() ?: continue
            result[uid] = mah
        }
        return result
    }

    /** 解析 dumpsys 中的 UID 文本：应用 UID 形如 u0a123，系统 UID 为纯数字 */
    private fun parseUid(raw: String): Int? {
        raw.toIntOrNull()?.let { return it }
        val m = appUidRegex.find(raw) ?: return null
        val user = m.groupValues[1].toIntOrNull() ?: return null
        val appId = m.groupValues[2].toIntOrNull() ?: return null
        return user * PER_USER_RANGE + FIRST_APPLICATION_UID + appId
    }
}
