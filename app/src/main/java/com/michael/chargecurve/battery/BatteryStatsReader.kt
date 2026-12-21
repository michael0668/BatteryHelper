package com.michael.chargecurve.battery

/**
 * 读取系统 BatteryStats 中按 UID 估算的耗电量与后台运行时长，
 * 用于补充应用前台/后台耗电统计。
 */
object BatteryStatsReader {

    data class UidStats(
        val totalMah: Float,
        /** 后台状态（bg + fgs）估算耗电；旧版 dumpsys 无状态拆分时为 null */
        val backgroundMah: Float? = null,
        /** 后台状态（bg + fgs）运行时长（毫秒）；旧版无状态拆分时为 null */
        val backgroundMs: Long? = null
    )

    /** 只输出各 UID 的估算耗电行，避免整份 dumpsys 输出过大（新版本为 UID，旧版本为 Uid） */
    private const val CMD =
        "dumpsys batterystats --charged | grep -E '^ +(UID|Uid) '"

    private const val FIRST_APPLICATION_UID = 10000
    private const val PER_USER_RANGE = 100000

    private val uidLineRegex = Regex(
        """^\s*(?:UID|Uid)\s+([^:\s]+)\s*:\s*([-+]?[0-9]*\.?[0-9]+(?:[eE][-+]?[0-9]+)?)(.*)$"""
    )
    private val stateRegex = Regex(
        """\s+(fg|bg|fgs|cached):\s+([-+]?[0-9]*\.?[0-9]+(?:[eE][-+]?[0-9]+)?)(?:\s+\(([^)]*)\))?"""
    )
    private val durationRegex = Regex("""(\d+)(ms|d|h|m|s)""")
    private val appUidRegex = Regex("""u(\d+)a(\d+)""")

    /** 读取失败时返回 null；成功但尚无任何应用记录时返回空 Map */
    fun read(): Map<Int, UidStats>? {
        val out = RootShell.exec(CMD, timeoutMs = 8000) ?: return null
        return parse(out)
    }

    internal fun parse(output: String): Map<Int, UidStats> {
        val result = mutableMapOf<Int, UidStats>()
        for (line in output.lineSequence()) {
            val m = uidLineRegex.find(line) ?: continue
            val uid = parseUid(m.groupValues[1]) ?: continue
            if (uid < FIRST_APPLICATION_UID) continue
            val totalMah = m.groupValues[2].toFloatOrNull() ?: continue
            val states = stateRegex.findAll(m.groupValues[3]).toList()
            if (states.isEmpty()) {
                result[uid] = UidStats(totalMah)
                continue
            }
            var backgroundMah = 0f
            var backgroundMs = 0L
            for (state in states) {
                val name = state.groupValues[1]
                if (name != "bg" && name != "fgs") continue
                backgroundMah += state.groupValues[2].toFloatOrNull() ?: 0f
                val duration = state.groups[3]?.value
                if (!duration.isNullOrBlank()) {
                    backgroundMs += parseDurationMs(duration)
                }
            }
            result[uid] = UidStats(totalMah, backgroundMah, backgroundMs)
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

    /** 解析形如 "1h 6m 44s 186ms" 的时长文本 */
    private fun parseDurationMs(text: String): Long {
        var result = 0L
        for (m in durationRegex.findAll(text)) {
            val value = m.groupValues[1].toLongOrNull() ?: continue
            result += when (m.groupValues[2]) {
                "d" -> value * 86_400_000L
                "h" -> value * 3_600_000L
                "m" -> value * 60_000L
                "s" -> value * 1_000L
                "ms" -> value
                else -> 0L
            }
        }
        return result
    }
}
