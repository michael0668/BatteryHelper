package com.michael.chargecurve.ui

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import com.github.mikephil.charting.charts.LineChart
import com.google.android.material.chip.Chip
import com.michael.chargecurve.data.AppUsage
import com.michael.chargecurve.data.ChargeDatabase
import com.michael.chargecurve.data.Sample
import com.michael.chargecurve.data.Session
import com.michael.chargecurve.data.SessionStats
import com.michael.chargecurve.databinding.FragmentHistoryDetailBinding
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

class HistoryDetailFragment : Fragment() {

    private data class Section(val container: View, val title: TextView, val chart: LineChart)

    private var _binding: FragmentHistoryDetailBinding? = null
    private val binding get() = _binding!!

    private val selectedMetrics = Metric.values().toMutableSet()
    private var allSamples: List<Sample> = emptyList()
    private lateinit var sections: Map<Metric, Section>

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentHistoryDetailBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        sections = mapOf(
            Metric.POWER to Section(binding.sectionPower, binding.titlePower, binding.chartPower),
            Metric.VOLTAGE to Section(binding.sectionVoltage, binding.titleVoltage, binding.chartVoltage),
            Metric.CURRENT to Section(binding.sectionCurrent, binding.titleCurrent, binding.chartCurrent),
            Metric.TEMP to Section(binding.sectionTemp, binding.titleTemp, binding.chartTemp),
            Metric.CAPACITY to Section(binding.sectionCapacity, binding.titleCapacity, binding.chartCapacity)
        )
        Metric.values().forEach { metric ->
            val s = sections.getValue(metric)
            s.title.text = "${getString(metric.labelRes)} (${metric.unit})"
            ChartHelper.setup(s.chart, metric.unit)
        }

        selectedMetrics.clear()
        selectedMetrics.addAll(ChartPrefs.loadSelection(requireContext()))
        Metric.values().forEach { metric ->
            val chip = Chip(requireContext()).apply {
                id = View.generateViewId()
                text = getString(metric.labelRes)
                isCheckable = true
                isChecked = metric in selectedMetrics
                setOnCheckedChangeListener { _, checked ->
                    if (checked) selectedMetrics.add(metric) else selectedMetrics.remove(metric)
                    ChartPrefs.saveSelection(requireContext(), selectedMetrics)
                    render()
                }
            }
            binding.metricChips.addView(chip)
        }

        val sessionId = requireArguments().getLong(ARG_SESSION_ID)
        viewLifecycleOwner.lifecycleScope.launch {
            val db = ChargeDatabase.get(requireContext())
            val result = withContext(Dispatchers.IO) {
                val samples = db.sampleDao().getBySession(sessionId)
                val s = db.sampleDao().getStats(sessionId)
                val au = db.appUsageDao().getBySession(sessionId)
                val session = db.sessionDao().getById(sessionId)
                Triple(samples, s, au) to session
            }
            val (list, stats, appUsage) = result.first
            val session = result.second
            // 按会话类型只显示对应的统计卡片（充电记录只显示充电，放电记录只显示放电）
            val isCharge = session?.charging == true
            binding.detailChargeCard.visibility = if (isCharge) View.VISIBLE else View.GONE
            binding.detailDischargeCard.visibility = if (isCharge) View.GONE else View.VISIBLE
            allSamples = downsample(list)
            render()
            stats?.let {
                showStats(it, session)
                showAppUsage(appUsage, it)
            }
        }
    }

    private fun render() {
        Metric.values().forEach { metric ->
            val s = sections.getValue(metric)
            if (metric in selectedMetrics) {
                s.container.visibility = View.VISIBLE
                ChartHelper.render(s.chart, allSamples, metric, ChartHelper.color(requireContext(), metric))
            } else {
                s.container.visibility = View.GONE
            }
        }
    }

    /** 抽样到最多 [max] 个点，避免历史数据过大导致卡顿 */
    private fun downsample(list: List<Sample>, max: Int = 2000): List<Sample> {
        if (list.size <= max) return list
        val step = list.size.toDouble() / max
        val result = ArrayList<Sample>(max)
        var i = 0.0
        while (result.size < max) {
            result.add(list[i.toInt()])
            i += step
        }
        return result
    }

    /**
     * 显示该会话的应用耗电估算：亮屏耗电按前台时长占亮屏时长比例分摊，
     * 息屏耗电单列为「息屏待机」。
     */
    private fun showAppUsage(usage: List<AppUsage>, stats: SessionStats) {
        val onSec = stats.dischargeOnSec
        val onMah = stats.dischargeOnMah
        val offMah = stats.dischargeOffMah
        val totalMah = onMah + offMah
        if (totalMah <= 0f && usage.isEmpty()) {
            binding.detailAppUsageCard.visibility = View.GONE
            return
        }
        binding.detailAppUsageCard.visibility = View.VISIBLE
        binding.detailAppUsageContainer.removeAllViews()

        val pm = requireContext().packageManager
        for (u in usage.take(10)) {
            val label = try {
                pm.getApplicationLabel(pm.getApplicationInfo(u.packageName, 0)).toString()
            } catch (e: Exception) {
                u.packageName
            }
            val mah = if (onSec > 0) u.seconds.toFloat() / onSec * onMah else 0f
            addAppUsageRow(label, mah, if (totalMah > 0f) mah / totalMah * 100 else 0f)
        }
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
        binding.detailAppUsageContainer.addView(row)
    }

    private fun showStats(stats: SessionStats, session: Session?) {
        // 充电统计
        val chargeDur = stats.chargeOnSec + stats.chargeOffSec
        binding.detailChargeMah.text = String.format(Locale.US, "%.0f mAh", stats.chargeMah)
        binding.detailChargeDur.text = formatDuration(chargeDur)
        binding.detailChargeScreen.text = String.format(
            Locale.US, "亮屏 %.0f · 息屏 %.0f mAh", stats.chargeOnMah, stats.chargeOffMah
        )
        // 充满耗时（首次充到 100% 或电流为 0）
        val fullMs = session?.fullChargeDurationMs
        if (fullMs != null) {
            binding.detailChargeFullTime.visibility = View.VISIBLE
            binding.detailChargeFullTime.text = "充满耗时 ${formatDuration(fullMs / 1000)}"
        } else {
            binding.detailChargeFullTime.visibility = View.GONE
        }
        // 放电统计
        val dischargeDur = stats.dischargeOnSec + stats.dischargeOffSec
        binding.detailDischargeMah.text = String.format(Locale.US, "%.0f mAh", stats.dischargeMah)
        binding.detailDischargeDur.text = formatDuration(dischargeDur)
        binding.detailDischargeScreen.text = String.format(
            Locale.US, "亮屏 %.0f · 息屏 %.0f mAh", stats.dischargeOnMah, stats.dischargeOffMah
        )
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

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }

    companion object {
        private const val ARG_SESSION_ID = "session_id"

        fun newInstance(sessionId: Long): HistoryDetailFragment = HistoryDetailFragment().apply {
            arguments = Bundle().apply { putLong(ARG_SESSION_ID, sessionId) }
        }
    }
}
