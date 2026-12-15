package com.michael.chargecurve.ui

import android.app.AlertDialog
import android.os.Bundle
import android.text.InputType
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.lifecycle.lifecycleScope
import com.github.mikephil.charting.components.XAxis
import com.github.mikephil.charting.data.Entry
import com.github.mikephil.charting.data.LineData
import com.github.mikephil.charting.data.LineDataSet
import com.github.mikephil.charting.formatter.ValueFormatter
import com.michael.chargecurve.R
import com.michael.chargecurve.battery.BatteryReading
import com.michael.chargecurve.data.SettingsPrefs
import com.michael.chargecurve.databinding.FragmentHealthBinding
import com.michael.chargecurve.service.ChargeMonitorService
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** 电池健康 tab：复刻 AccuBattery 电池健康页（电池寿命、容量图、充放电估算、损耗） */
class HealthFragment : Fragment() {

    private var _binding: FragmentHealthBinding? = null
    private val binding get() = _binding!!

    private val historyViewModel: HistoryViewModel by viewModels()
    private var sessionsWithStats: List<SessionWithStats> = emptyList()
    private var lastReading: BatteryReading? = null
    private var designOverrideMah = 0

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentHealthBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        designOverrideMah = SettingsPrefs.getDesignCapacityOverride(requireContext())
        setupChart()

        // BMS 数据（root 读 sysfs；无 root 回退 BatteryManager）
        viewLifecycleOwner.lifecycleScope.launch {
            combine(ChargeMonitorService.chargeReading, ChargeMonitorService.dischargeReading) { c, d ->
                if (ChargeMonitorService.isCharging.value) (c ?: d) else (d ?: c)
            }.collect { render(it) }
        }

        // 充放电积分估算容量（基于历史完整会话）
        viewLifecycleOwner.lifecycleScope.launch {
            historyViewModel.sessionWithStats.collect { list ->
                sessionsWithStats = list
                renderEstimate()
            }
        }

        binding.btnSetDesignCapacity.setOnClickListener { showDesignCapacityDialog() }
    }

    private fun setupChart() {
        binding.healthChart.apply {
            description.isEnabled = false
            setTouchEnabled(true)
            setDrawGridBackground(false)
            axisRight.isEnabled = false
            legend.isEnabled = false
            setNoDataText("")
            xAxis.position = XAxis.XAxisPosition.BOTTOM
            xAxis.setDrawGridLines(false)
            xAxis.labelCount = 4
            axisLeft.setLabelCount(4, false)
            val axisColor = ContextCompat.getColor(requireContext(), R.color.text_secondary)
            axisLeft.textColor = axisColor
            xAxis.textColor = axisColor
            setDragEnabled(true)
            setDragXEnabled(true)
            setDragYEnabled(false)
            setScaleEnabled(true)
            setPinchZoom(true)
            setHighlightPerDragEnabled(true)
            setDoubleTapToZoomEnabled(false)
            marker = CapacityMarkerView(requireContext())
        }
    }

    private fun render(r: BatteryReading?) {
        lastReading = r
        val full = r?.chargeFullMah ?: 0
        val design = effectiveDesignCapacity(r)
        binding.healthPercent.text = if (full > 0 && design > 0) {
            String.format(Locale.US, "%.1f%%", full * 100f / design)
        } else "--"
        binding.healthFullCap.text = if (full > 0) String.format(Locale.US, "%,d mAh", full) else "--"
        binding.healthDesignCap.text = if (design > 0) String.format(Locale.US, "%,d mAh", design) else "--"
        binding.healthCycleCount.text = r?.cycleCount?.let { "$it 次" } ?: "--"
        renderEstimate()
    }

    private fun effectiveDesignCapacity(r: BatteryReading?): Int {
        if (designOverrideMah > 0) return designOverrideMah
        return (r ?: lastReading)?.chargeFullDesignMah ?: 0
    }

    private fun showDesignCapacityDialog() {
        val currentDesign = effectiveDesignCapacity(lastReading)
        val input = EditText(requireContext()).apply {
            inputType = InputType.TYPE_CLASS_NUMBER
            hint = "设计容量 (mAh)"
            if (currentDesign > 0) setText(currentDesign.toString())
        }
        AlertDialog.Builder(requireContext())
            .setTitle("设置设计容量")
            .setView(input)
            .setPositiveButton("确定") { _, _ ->
                val v = input.text.toString().toIntOrNull()
                if (v != null && v > 0) {
                    designOverrideMah = v
                    SettingsPrefs.setDesignCapacityOverride(requireContext(), v)
                    render(lastReading)
                }
            }
            .setNeutralButton("恢复自动") { _, _ ->
                designOverrideMah = 0
                SettingsPrefs.setDesignCapacityOverride(requireContext(), 0)
                render(lastReading)
            }
            .setNegativeButton("取消", null)
            .show()
    }

    /** 基于历史会话积分估算满容量：充入/放出的 mAh ÷ (电量变化% / 100) */
    private fun renderEstimate() {
        var chargeWeightedSum = 0.0
        var chargeWeight = 0
        var chargeCount = 0
        var dischargeWeightedSum = 0.0
        var dischargeWeight = 0
        var dischargeCount = 0
        val points = ArrayList<Pair<Long, Float>>()

        for (item in sessionsWithStats) {
            val session = item.session
            val stats = item.stats ?: continue
            val endCapacity = session.endCapacity ?: continue
            val endTime = session.endTime ?: continue
            if (session.charging) {
                val delta = endCapacity - session.startCapacity
                val mah = stats.chargeMah.toDouble()
                if (delta >= 20 && mah > 0) {
                    val estimated = mah * 100.0 / delta
                    if (estimated in 500.0..20000.0) {
                        chargeWeightedSum += estimated * delta
                        chargeWeight += delta
                        chargeCount++
                        points.add(endTime to estimated.toFloat())
                    }
                }
            } else {
                val delta = session.startCapacity - endCapacity
                val mah = stats.dischargeMah.toDouble()
                if (delta >= 20 && mah > 0) {
                    val estimated = mah * 100.0 / delta
                    if (estimated in 500.0..20000.0) {
                        dischargeWeightedSum += estimated * delta
                        dischargeWeight += delta
                        dischargeCount++
                        points.add(endTime to estimated.toFloat())
                    }
                }
            }
        }
        points.sortBy { it.first }

        val design = effectiveDesignCapacity(lastReading)
        val totalWeight = chargeWeight + dischargeWeight
        if (totalWeight > 0) {
            val chargeEstimate = if (chargeWeight > 0) chargeWeightedSum / chargeWeight else 0.0
            val dischargeEstimate = if (dischargeWeight > 0) dischargeWeightedSum / dischargeWeight else 0.0
            val mixed = (chargeWeightedSum + dischargeWeightedSum) / totalWeight
            binding.estimateFullCap.text = String.format(Locale.US, "%.0f mAh", mixed)
            binding.estimateCharge.text = if (chargeWeight > 0) {
                String.format(Locale.US, "%.0f mAh (%d 段)", chargeEstimate, chargeCount)
            } else "--"
            binding.estimateDischarge.text = if (dischargeWeight > 0) {
                String.format(Locale.US, "%.0f mAh (%d 段)", dischargeEstimate, dischargeCount)
            } else "--"
            binding.estimateHealth.text = if (design > 0) {
                String.format(Locale.US, "%.1f%%", mixed / design * 100.0)
            } else "--"
            binding.estimateHint.text = "按完整充放电会话（电量变化 ≥ 20%）电流积分加权估算"
        } else {
            binding.estimateFullCap.text = "--"
            binding.estimateCharge.text = "--"
            binding.estimateDischarge.text = "--"
            binding.estimateHealth.text = "--"
            binding.estimateHint.text = "暂无足够记录（需要电量变化 ≥ 20% 的完整充放电会话）"
        }

        renderChart(points)
        renderSummary(points)
        renderLoss(points)
    }

    /** 容量-时间变化图：每个有效充放电会话一个估算容量点 */
    private fun renderChart(points: List<Pair<Long, Float>>) {
        if (points.isEmpty()) {
            binding.healthChart.visibility = View.GONE
            binding.healthChartEmpty.visibility = View.VISIBLE
            return
        }
        binding.healthChart.visibility = View.VISIBLE
        binding.healthChartEmpty.visibility = View.GONE
        val start = points.first().first
        val entries = points.map { (t, v) -> Entry((t - start) / 1000f, v) }
        val color = ContextCompat.getColor(requireContext(), R.color.primary)
        val dataSet = LineDataSet(entries, "").apply {
            this.color = color
            setCircleColor(color)
            setDrawCircleHole(false)
            circleRadius = 4f
            setDrawCircles(true)
            setDrawValues(false)
            lineWidth = 2f
            mode = LineDataSet.Mode.LINEAR
            setDrawFilled(false)
        }
        binding.healthChart.xAxis.valueFormatter = object : ValueFormatter() {
            private val fmt = SimpleDateFormat("MM-dd", Locale.getDefault())
            override fun getFormattedValue(value: Float): String =
                fmt.format(Date(start + (value * 1000).toLong()))
        }
        (binding.healthChart.marker as? CapacityMarkerView)?.startTime = start
        binding.healthChart.data = LineData(dataSet)
        binding.healthChart.invalidate()
    }

    private fun renderSummary(points: List<Pair<Long, Float>>) {
        if (points.isEmpty()) {
            binding.healthMovingAvg.text = "--"
            binding.healthYearlyLoss.text = "--"
            return
        }
        val recent = points.takeLast(5).map { it.second.toDouble() }
        binding.healthMovingAvg.text = String.format(Locale.US, "%.0f mAh", recent.average())
        val loss = yearlyLossPercent(points)
        binding.healthYearlyLoss.text = if (loss != null) String.format(Locale.US, "%.1f%%/年", loss) else "--"
    }

    private fun renderLoss(points: List<Pair<Long, Float>>) {
        fun lossFor(days: Int?): String {
            val sub = if (days == null) {
                points
            } else {
                val end = points.lastOrNull()?.first ?: return "--"
                val cutoff = end - days * 86400000L
                points.filter { it.first >= cutoff }
            }
            val loss = yearlyLossPercent(sub)
            return if (loss != null) String.format(Locale.US, "%.1f%%/年", loss) else "--"
        }
        binding.lossWeek.text = lossFor(7)
        binding.lossMonth.text = lossFor(30)
        binding.lossYear.text = lossFor(365)
        binding.lossAll.text = lossFor(null)
    }

    /** 线性回归求年化容量损耗率（%）；样本不足返回 null */
    private fun yearlyLossPercent(points: List<Pair<Long, Float>>): Double? {
        if (points.size < 2) return null
        val start = points.first().first
        val xs = points.map { (it.first - start) / 86400000.0 }
        val ys = points.map { it.second.toDouble() }
        val meanX = xs.average()
        val meanY = ys.average()
        if (meanY <= 0) return null
        var num = 0.0
        var den = 0.0
        for (i in xs.indices) {
            num += (xs[i] - meanX) * (ys[i] - meanY)
            den += (xs[i] - meanX) * (xs[i] - meanX)
        }
        if (den <= 0) return null
        val slope = num / den
        return -slope * 365.0 / meanY * 100.0
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }
}
