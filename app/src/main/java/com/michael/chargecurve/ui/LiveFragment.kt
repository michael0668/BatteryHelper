package com.michael.chargecurve.ui

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import com.michael.chargecurve.battery.BatteryReading
import com.michael.chargecurve.databinding.FragmentLiveBinding
import com.michael.chargecurve.service.ChargeMonitorService
import com.michael.chargecurve.service.ChargeStats
import com.michael.chargecurve.service.DischargeStats
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 充电/放电标签页：仪表盘 + 实时读数 +（放电页）电池使用情况统计。
 */
class LiveFragment : Fragment() {

    private var _binding: FragmentLiveBinding? = null
    private val binding get() = _binding!!

    private val isCharge: Boolean get() = requireArguments().getBoolean(ARG_IS_CHARGE)

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentLiveBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        // 电池循环次数（root 读 sysfs cycle_count；无 root 用 BatteryManager）
        viewLifecycleOwner.lifecycleScope.launch {
            combine(ChargeMonitorService.chargeReading, ChargeMonitorService.dischargeReading) { c, d ->
                c?.cycleCount ?: d?.cycleCount
            }.collect { cycles ->
                binding.cycleCountText.text = if (cycles != null) "循环次数 $cycles 次" else "循环次数 --"
            }
        }

        if (isCharge) {
            // 充电页：仅充电中显示实时读数，未充电时显示空状态（--）
            viewLifecycleOwner.lifecycleScope.launch {
                combine(ChargeMonitorService.isCharging, ChargeMonitorService.chargeReading) { charging, r ->
                    if (charging) r else null
                }.collect { updateReading(it) }
            }
        } else {
            viewLifecycleOwner.lifecycleScope.launch {
                ChargeMonitorService.dischargeReading.collect { updateReading(it) }
            }
        }

        // 充电页：隐藏预计可用，显示充电统计卡片 + 状态提示
        if (isCharge) {
            binding.dashEstimatedLayout.visibility = View.GONE
            binding.chargeStatsCard.visibility = View.VISIBLE
            viewLifecycleOwner.lifecycleScope.launch {
                combine(ChargeMonitorService.isCharging, ChargeMonitorService.isPlugged) { charging, plugged ->
                    charging to plugged
                }.collect { (charging, plugged) ->
                    when {
                        charging -> binding.statusHint.visibility = View.GONE
                        plugged -> {
                            binding.statusHint.visibility = View.VISIBLE
                            binding.statusHint.text = "已插电·未充电（达到充电上限或暂停充电），下方为上次充电统计"
                        }
                        else -> {
                            binding.statusHint.visibility = View.VISIBLE
                            binding.statusHint.text = "当前未充电，下方为上次充电统计"
                        }
                    }
                }
            }
            viewLifecycleOwner.lifecycleScope.launch {
                ChargeMonitorService.chargeStats.collect { stats ->
                    updateChargeUsage(stats, (ChargeMonitorService.chargeReading.value ?: ChargeMonitorService.dischargeReading.value)?.chargeFullMah ?: 0)
                }
            }
        }

        // 放电页额外展示"电池使用情况"统计卡片（始终展开，不折叠）
        if (!isCharge) {
            binding.usageCard.visibility = View.VISIBLE
            binding.usageContent.visibility = View.VISIBLE
            binding.usageArrow.visibility = View.GONE
            viewLifecycleOwner.lifecycleScope.launch {
                launch {
                    ChargeMonitorService.dischargeStats.collect { stats ->
                        val r = ChargeMonitorService.dischargeReading.value
                        updateUsage(stats, r?.chargeFullMah ?: 0, r?.capacity ?: 0)
                    }
                }
                launch {
                    ChargeMonitorService.appUsage.collect { usage ->
                        updateAppUsage(usage, ChargeMonitorService.dischargeStats.value)
                    }
                }
            }
            // 插电未充电（如达到充电上限）时提示，不计入放电统计
            viewLifecycleOwner.lifecycleScope.launch {
                combine(ChargeMonitorService.isCharging, ChargeMonitorService.isPlugged) { charging, plugged ->
                    charging to plugged
                }.collect { (charging, plugged) ->
                    if (plugged && !charging) {
                        binding.statusHint.visibility = View.VISIBLE
                        binding.statusHint.text = "已插电·未充电（达到充电上限或暂停充电），不计入放电统计"
                    } else {
                        binding.statusHint.visibility = View.GONE
                    }
                }
            }
        }
    }

    private fun updateUsage(stats: DischargeStats, fullMah: Int, capacity: Int) {
        val totalMah = stats.screenOnMah + stats.screenOffMah
        val totalMs = stats.screenOnMs + stats.screenOffMs
        val totalSec = totalMs / 1000
        val onSec = stats.screenOnMs / 1000
        val offSec = stats.screenOffMs / 1000

        val onRate = ratePercentPerHour(stats.screenOnMah, onSec, fullMah)
        val offRate = ratePercentPerHour(stats.screenOffMah, offSec, fullMah)
        val mixedRate = ratePercentPerHour(totalMah, totalSec, fullMah)

        // 电池使用情况（网格卡片）
        binding.usageTotalPercent.text = String.format(Locale.US, "%.1f%%", percentOf(totalMah, fullMah))
        binding.usageTotalDetail.text = String.format(Locale.US, "%s · %.0f mAh", formatDuration(totalSec), totalMah)
        binding.usageOnPercent.text = String.format(Locale.US, "%.1f%%", percentOf(stats.screenOnMah, fullMah))
        binding.usageOnDetail.text = String.format(Locale.US, "%s · %.0f mAh", formatDuration(onSec), stats.screenOnMah)
        binding.usageOffPercent.text = String.format(Locale.US, "%.1f%%", percentOf(stats.screenOffMah, fullMah))
        binding.usageOffDetail.text = String.format(Locale.US, "%s · %.0f mAh", formatDuration(offSec), stats.screenOffMah)

        // 放电速度（%/h + 平均电流）
        binding.rateMixedPercent.text = String.format(Locale.US, "%.2f%%/h", mixedRate)
        binding.rateMixedMa.text = String.format(Locale.US, "%.0f mA", avgMa(totalMah, totalSec))
        binding.rateOnPercent.text = String.format(Locale.US, "%.2f%%/h", onRate)
        binding.rateOnMa.text = String.format(Locale.US, "%.0f mA", avgMa(stats.screenOnMah, onSec))
        binding.rateOffPercent.text = String.format(Locale.US, "%.2f%%/h", offRate)
        binding.rateOffMa.text = String.format(Locale.US, "%.0f mA", avgMa(stats.screenOffMah, offSec))

        // 顶部仪表盘预估时间
        val screenOnTime = if (onRate > 0) capacity / onRate else 0f
        val screenOffTime = if (offRate > 0) capacity / offRate else 0f
        val mixedTime = if (mixedRate > 0) capacity / mixedRate else 0f
        binding.dashScreenOn.text = String.format(Locale.US, "亮屏 %.1f 小时", screenOnTime)
        binding.dashScreenOff.text = String.format(Locale.US, "息屏 %.1f 小时", screenOffTime)
        binding.dashMixed.text = String.format(Locale.US, "混合 %.1f 小时", mixedTime)
    }

    /** 更新充电统计卡片：充电完成统计 + 充电速度 */
    private fun updateChargeUsage(stats: ChargeStats, fullMah: Int) {
        val totalMah = stats.screenOnMah + stats.screenOffMah
        val totalMs = stats.screenOnMs + stats.screenOffMs
        val totalSec = totalMs / 1000
        val onSec = stats.screenOnMs / 1000
        val offSec = stats.screenOffMs / 1000

        val onRate = ratePercentPerHour(stats.screenOnMah, onSec, fullMah)
        val offRate = ratePercentPerHour(stats.screenOffMah, offSec, fullMah)
        val mixedRate = ratePercentPerHour(totalMah, totalSec, fullMah)

        binding.chargeTotalValue.text = String.format(Locale.US, "%.0f mAh", totalMah)
        binding.chargeTotalSub.text = formatDuration(totalSec)
        binding.chargeStartValue.text = if (stats.startTime > 0) {
            SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(stats.startTime))
        } else "--"
        binding.chargeStartSub.text = ""

        binding.chargeOnValue.text = String.format(Locale.US, "%.0f mAh", stats.screenOnMah)
        binding.chargeOnSub.text = formatDuration(onSec)
        binding.chargeOffValue.text = String.format(Locale.US, "%.0f mAh", stats.screenOffMah)
        binding.chargeOffSub.text = formatDuration(offSec)

        binding.chargeRateMixedValue.text = String.format(Locale.US, "%.2f%%/h", mixedRate)
        binding.chargeRateMixedSub.text = String.format(Locale.US, "%.0f mA", avgMa(totalMah, totalSec))
        binding.chargeRateOnValue.text = String.format(Locale.US, "%.2f%%/h", onRate)
        binding.chargeRateOnSub.text = String.format(Locale.US, "%.0f mA", avgMa(stats.screenOnMah, onSec))
        binding.chargeRateOffValue.text = String.format(Locale.US, "%.2f%%/h", offRate)
        binding.chargeRateOffSub.text = String.format(Locale.US, "%.0f mA", avgMa(stats.screenOffMah, offSec))
    }

    private fun ratePercentPerHour(mah: Float, sec: Long, fullMah: Int): Float {
        if (fullMah <= 0 || sec <= 0) return 0f
        return (mah / fullMah) / (sec / 3600f) * 100f
    }

    private fun percentOf(mah: Float, fullMah: Int): Float {
        if (fullMah <= 0) return 0f
        return mah / fullMah * 100f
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

    /**
     * 应用耗电估算：亮屏耗电按各应用前台时长占亮屏时长的比例分摊，
     * 息屏耗电不计入应用，单列为「息屏待机」。
     */
    private fun updateAppUsage(usage: Map<String, Long>, stats: DischargeStats) {
        binding.appUsageContainer.removeAllViews()
        val onSec = stats.screenOnMs / 1000
        val onMah = stats.screenOnMah
        val offMah = stats.screenOffMah
        val totalMah = onMah + offMah
        if (totalMah <= 0f) return

        val pm = requireContext().packageManager
        val sorted = usage.entries.sortedByDescending { it.value }.take(10)
        for ((pkg, sec) in sorted) {
            val label = try {
                pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
            } catch (e: Exception) {
                pkg
            }
            val mah = if (onSec > 0) sec.toFloat() / onSec * onMah else 0f
            addAppUsageRow(label, mah, mah / totalMah * 100)
        }
        // 息屏待机（不计入前台应用）
        if (offMah > 0f) {
            addAppUsageRow("息屏待机", offMah, offMah / totalMah * 100)
        }
    }

    private fun addAppUsageRow(label: String, mah: Float, percent: Float) {
        val row = LinearLayout(requireContext()).apply {
            orientation = LinearLayout.HORIZONTAL
        }
        row.addView(TextView(requireContext()).apply {
            text = label
            textSize = 13f
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        })
        row.addView(TextView(requireContext()).apply {
            text = String.format(Locale.US, "%.1f mAh (%.0f%%)", mah, percent)
            textSize = 13f
        })
        binding.appUsageContainer.addView(row)
    }

    private fun updateReading(r: BatteryReading?) {
        binding.valuePower.text = r?.let { String.format(Locale.US, "%.1fW", it.powerMw / 1000f) } ?: "--"
        binding.valueVoltage.text = r?.let { String.format(Locale.US, "%dmV", it.voltageMv) } ?: "--"
        binding.valueCurrent.text = r?.let { String.format(Locale.US, "%.0fmA", it.currentMa.toFloat()) } ?: "--"
        binding.valueTemp.text = r?.let { String.format(Locale.US, "%.1f℃", it.tempC) } ?: "--"
        binding.valueCapacity.text = r?.let { "${it.capacity}%" } ?: "--"

        binding.progressPower.progress = r?.let { Metric.POWER.progress(it.powerMw / 1000f) } ?: 0
        binding.progressVoltage.progress = r?.let { Metric.VOLTAGE.progress(it.voltageMv.toFloat()) } ?: 0
        binding.progressCurrent.progress = r?.let { Metric.CURRENT.progress(it.currentMa.toFloat()) } ?: 0
        binding.progressTemp.progress = r?.let { Metric.TEMP.progress(it.tempC) } ?: 0
        binding.progressCapacity.progress = r?.let { Metric.CAPACITY.progress(it.capacity.toFloat()) } ?: 0

        // 电量圆环
        binding.capacityRing.progress = r?.capacity ?: 0
        binding.capacityText.text = r?.let { "${it.capacity}%" } ?: "--%"
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }

    companion object {
        private const val ARG_IS_CHARGE = "is_charge"

        fun newInstance(isCharge: Boolean): LiveFragment = LiveFragment().apply {
            arguments = Bundle().apply { putBoolean(ARG_IS_CHARGE, isCharge) }
        }
    }
}
