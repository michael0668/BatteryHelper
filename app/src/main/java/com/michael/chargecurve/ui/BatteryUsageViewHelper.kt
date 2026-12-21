package com.michael.chargecurve.ui

import android.content.Context
import android.text.TextUtils
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import com.google.android.material.tabs.TabLayout
import com.michael.chargecurve.R
import com.michael.chargecurve.databinding.ViewBatteryUsageBinding
import java.util.Locale

/** 放电页与历史详情共用的「电池使用情况」组件绑定逻辑 */
object BatteryUsageViewHelper {

    data class UsageItem(
        val packageName: String,
        val seconds: Long,
        val mah: Float,
        val bgMah: Float = 0f,
        val bgSeconds: Long = 0
    )

    private data class RowData(
        val label: String,
        val seconds: Long,
        val mah: Float,
        val percent: Float,
        val speedMa: Float,
        val isStandby: Boolean,
        val fgMah: Float = 0f,
        val bgMah: Float = 0f,
        val bgSeconds: Long = 0
    )

    fun bind(
        context: Context,
        view: ViewBatteryUsageBinding,
        totalMah: Float,
        totalSec: Long,
        onMah: Float,
        onSec: Long,
        offMah: Float,
        offSec: Long,
        fullMah: Int,
        usage: List<UsageItem>
    ) {
        // 顶部汇总
        view.usageTotalPercent.text = percentText(totalMah, fullMah)
        view.usageTotalDetail.text = String.format(
            Locale.US, "%s · %.0f mAh", formatDuration(totalSec), totalMah
        )
        view.usageOnPercent.text = percentText(onMah, fullMah)
        view.usageOnDetail.text = String.format(
            Locale.US, "%s · %.0f mAh", formatDuration(onSec), onMah
        )
        view.usageOffPercent.text = percentText(offMah, fullMah)
        view.usageOffDetail.text = String.format(
            Locale.US, "%s · %.0f mAh", formatDuration(offSec), offMah
        )

        // 放电速度汇总
        val mixedRate = ratePercentPerHour(totalMah, totalSec, fullMah)
        val onRate = ratePercentPerHour(onMah, onSec, fullMah)
        val offRate = ratePercentPerHour(offMah, offSec, fullMah)
        view.rateMixedPercent.text = String.format(Locale.US, "%.2f%%/h", mixedRate)
        view.rateMixedMa.text = String.format(Locale.US, "%.0f mA", avgMa(totalMah, totalSec))
        view.rateOnPercent.text = String.format(Locale.US, "%.2f%%/h", onRate)
        view.rateOnMa.text = String.format(Locale.US, "%.0f mA", avgMa(onMah, onSec))
        view.rateOffPercent.text = String.format(Locale.US, "%.2f%%/h", offRate)
        view.rateOffMa.text = String.format(Locale.US, "%.0f mA", avgMa(offMah, offSec))

        setupTabs(view)

        // 各应用统计：优先使用按实际电流归因的 mah，旧记录回退为按前台时长分摊
        val pm = context.packageManager
        val fallbackSecTotal = usage.filter { it.mah <= 0f }.sumOf { it.seconds }
        val fallbackDenom = maxOf(onSec, fallbackSecTotal)
        val appRows = usage.mapNotNull { item ->
            val label = try {
                pm.getApplicationLabel(pm.getApplicationInfo(item.packageName, 0)).toString()
            } catch (_: Exception) {
                item.packageName
            }
            val fgMah = if (item.mah > 0f) {
                item.mah
            } else if (fallbackDenom > 0) {
                item.seconds.toFloat() / fallbackDenom * onMah
            } else {
                0f
            }
            val bgMah = item.bgMah.coerceAtLeast(0f)
            // 应用耗电包含前台按电流归因的放电量与系统估算的后台放电量
            val mah = fgMah + bgMah
            val percent = if (totalMah > 0f) (mah / totalMah * 100f).coerceIn(0f, 100f) else 0f
            val speedMa = if (item.seconds > 0) fgMah * 3600f / item.seconds else 0f
            RowData(
                label = label,
                seconds = item.seconds,
                mah = mah,
                percent = percent,
                speedMa = speedMa,
                isStandby = false,
                fgMah = fgMah,
                bgMah = bgMah,
                bgSeconds = item.bgSeconds
            )
        }
        // 后台应用耗电已从息屏总耗电中分摊出来，息屏待机只保留剩余部分
        val bgTotal = appRows.fold(0f) { acc, row -> acc + row.bgMah }
        val standbyMah = (offMah - bgTotal).coerceAtLeast(0f)
        val standby = if (offMah > 0f) {
            RowData(
                label = "息屏待机",
                seconds = offSec,
                mah = standbyMah,
                percent = if (totalMah > 0f) standbyMah / totalMah * 100f else 0f,
                speedMa = if (offSec > 0) standbyMah * 3600f / offSec else 0f,
                isStandby = true
            )
        } else null

        // 应用耗电 tab：按放电量降序
        view.appUsageContainer.removeAllViews()
        val usageRows = appRows.sortedWith(
            compareByDescending<RowData> { it.mah }.thenByDescending { it.seconds }
        ).take(10)
        for (row in usageRows) {
            view.appUsageContainer.addView(buildUsageRow(context, row))
        }
        if (standby != null) {
            view.appUsageContainer.addView(buildUsageRow(context, standby))
        }

        // 放电速度 tab：按放电速度降序
        view.speedContainer.removeAllViews()
        val speedRows = appRows
            .filter { it.seconds > 0 }
            .sortedByDescending { it.speedMa }
            .take(10)
        for (row in speedRows) {
            view.speedContainer.addView(buildSpeedRow(context, row))
        }
        if (standby != null) {
            view.speedContainer.addView(buildSpeedRow(context, standby))
        }
    }

    private fun setupTabs(view: ViewBatteryUsageBinding) {
        if (view.usageTabs.tabCount > 0) return
        view.usageTabs.addTab(view.usageTabs.newTab().setText("应用耗电"))
        view.usageTabs.addTab(view.usageTabs.newTab().setText("放电速度"))
        view.usageTabs.addOnTabSelectedListener(object : TabLayout.OnTabSelectedListener {
            override fun onTabSelected(tab: TabLayout.Tab) {
                val showApp = tab.position == 0
                view.appUsageContainer.visibility = if (showApp) View.VISIBLE else View.GONE
                view.speedContainer.visibility = if (showApp) View.GONE else View.VISIBLE
            }

            override fun onTabUnselected(tab: TabLayout.Tab) = Unit
            override fun onTabReselected(tab: TabLayout.Tab) = Unit
        })
    }

    private fun buildUsageRow(context: Context, row: RowData): LinearLayout {
        val density = context.resources.displayMetrics.density
        val container = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, (5 * density).toInt(), 0, (5 * density).toInt())
        }
        val line1 = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        line1.addView(TextView(context).apply {
            text = row.label
            textSize = 13f
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        })
        line1.addView(TextView(context).apply {
            text = String.format(Locale.US, "%.1f mAh · %.0f%%", row.mah, row.percent)
            textSize = 13f
            maxLines = 1
        })
        container.addView(line1)
        if (row.isStandby) {
            container.addView(subTextView(context, "息屏时长 ${formatDuration(row.seconds)}"))
        } else {
            container.addView(
                subTextView(
                    context,
                    String.format(
                        Locale.US, "前台 %s · %.1f mAh",
                        formatDuration(row.seconds), row.fgMah
                    )
                )
            )
            if (row.bgSeconds > 0 || row.bgMah > 0.05f) {
                val bgTime = if (row.bgSeconds > 0) formatDuration(row.bgSeconds) else "--"
                container.addView(
                    subTextView(
                        context,
                        String.format(
                            Locale.US, "后台 %s · %.1f mAh", bgTime, row.bgMah
                        )
                    )
                )
            }
        }
        return container
    }

    private fun subTextView(context: Context, textValue: String): TextView {
        return TextView(context).apply {
            text = textValue
            textSize = 11f
            setTextColor(ContextCompat.getColor(context, R.color.text_secondary))
        }
    }

    private fun buildSpeedRow(context: Context, row: RowData): LinearLayout {
        val density = context.resources.displayMetrics.density
        val container = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, (5 * density).toInt(), 0, (5 * density).toInt())
        }
        val line1 = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        line1.addView(TextView(context).apply {
            text = row.label
            textSize = 13f
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        })
        line1.addView(TextView(context).apply {
            text = if (row.speedMa > 0f) {
                String.format(Locale.US, "%.0f mA", row.speedMa)
            } else {
                "-- mA"
            }
            textSize = 13f
            setTypeface(android.graphics.Typeface.DEFAULT_BOLD)
            maxLines = 1
        })
        container.addView(line1)
        container.addView(TextView(context).apply {
            val suffix = when {
                row.isStandby -> formatDuration(row.seconds)
                row.bgSeconds > 0 || row.bgMah > 0.05f ->
                    "前台 ${formatDuration(row.seconds)} · 后台 ${formatDuration(row.bgSeconds)}"
                else -> "前台 ${formatDuration(row.seconds)}"
            }
            text = String.format(
                Locale.US, "%.1f mAh · %.0f%% · %s", row.mah, row.percent, suffix
            )
            textSize = 11f
            setTextColor(ContextCompat.getColor(context, R.color.text_secondary))
        })
        return container
    }

    private fun percentText(mah: Float, fullMah: Int): String {
        if (fullMah <= 0) return "--"
        return String.format(Locale.US, "%.1f%%", mah / fullMah * 100f)
    }

    private fun ratePercentPerHour(mah: Float, sec: Long, fullMah: Int): Float {
        if (fullMah <= 0 || sec <= 0) return 0f
        return (mah / fullMah) / (sec / 3600f) * 100f
    }

    private fun avgMa(mah: Float, sec: Long): Float {
        if (sec <= 0) return 0f
        return mah * 3600f / sec
    }

    private fun formatDuration(sec: Long): String {
        val h = sec / 3600
        val m = (sec % 3600) / 60
        val s = sec % 60
        return when {
            h > 0 -> "${h}小时${m}分"
            m > 0 -> "${m}分${s}秒"
            else -> "${s}秒"
        }
    }
}
