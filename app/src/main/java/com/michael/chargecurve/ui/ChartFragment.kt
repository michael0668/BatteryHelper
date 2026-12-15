package com.michael.chargecurve.ui

import android.content.Context
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import com.github.mikephil.charting.charts.LineChart
import com.google.android.material.chip.Chip
import com.google.android.material.tabs.TabLayout
import com.michael.chargecurve.R
import com.michael.chargecurve.data.Sample
import com.michael.chargecurve.databinding.FragmentChartBinding
import com.michael.chargecurve.service.ChargeMonitorService
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * 曲线图页：5 个指标独立曲线，顶部可切换充电/放电数据源。
 */
class ChartFragment : Fragment() {

    private data class Section(val container: View, val title: TextView, val chart: LineChart)

    private var _binding: FragmentChartBinding? = null
    private val binding get() = _binding!!

    private val selectedMetrics = Metric.values().toMutableSet()
    private var samples: List<Sample> = emptyList()
    private lateinit var sections: Map<Metric, Section>
    private var isCharge = true
    private var bufferJob: Job? = null

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentChartBinding.inflate(inflater, container, false)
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

        // 指标多选 chips（从持久化恢复上次选择）
        selectedMetrics.clear()
        selectedMetrics.addAll(loadSelection())
        Metric.values().forEach { metric ->
            val chip = Chip(requireContext()).apply {
                id = View.generateViewId()
                text = getString(metric.labelRes)
                isCheckable = true
                isChecked = metric in selectedMetrics
                setOnCheckedChangeListener { _, checked ->
                    if (checked) selectedMetrics.add(metric) else selectedMetrics.remove(metric)
                    saveSelection()
                    render()
                }
            }
            binding.metricChips.addView(chip)
        }

        // 充电/放电切换
        binding.chartTabs.addTab(binding.chartTabs.newTab().setText(R.string.tab_charge))
        binding.chartTabs.addTab(binding.chartTabs.newTab().setText(R.string.tab_discharge))
        binding.chartTabs.addOnTabSelectedListener(object : TabLayout.OnTabSelectedListener {
            override fun onTabSelected(tab: TabLayout.Tab?) {
                isCharge = tab?.position == 0
                subscribeBuffer()
            }

            override fun onTabUnselected(tab: TabLayout.Tab?) {}
            override fun onTabReselected(tab: TabLayout.Tab?) {}
        })

        // 默认选中放电标签（放电数据更常见），select 会触发 onTabSelected 完成订阅
        binding.chartTabs.getTabAt(1)?.select()
    }

    private fun subscribeBuffer() {
        bufferJob?.cancel()
        val flow = if (isCharge) ChargeMonitorService.chargeBuffer else ChargeMonitorService.dischargeBuffer
        samples = flow.value
        render()
        bufferJob = viewLifecycleOwner.lifecycleScope.launch {
            flow.collect {
                samples = it
                render()
            }
        }
    }

    private fun render() {
        Metric.values().forEach { metric ->
            val s = sections.getValue(metric)
            if (metric in selectedMetrics) {
                s.container.visibility = View.VISIBLE
                ChartHelper.render(s.chart, samples, metric, ChartHelper.color(requireContext(), metric))
            } else {
                s.container.visibility = View.GONE
            }
        }
    }

    /** 从 SharedPreferences 恢复上次勾选的指标，无记录时默认全选 */
    private fun loadSelection(): Set<Metric> {
        val prefs = requireContext().getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val selected = prefs.getStringSet(PREFS_KEY_SELECTED, null)
        return if (selected.isNullOrEmpty()) {
            Metric.values().toSet()
        } else {
            Metric.values().filter { it.name in selected }.toSet()
        }
    }

    private fun saveSelection() {
        val prefs = requireContext().getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit().putStringSet(PREFS_KEY_SELECTED, selectedMetrics.map { it.name }.toSet()).apply()
    }

    override fun onDestroyView() {
        super.onDestroyView()
        bufferJob?.cancel()
        _binding = null
    }

    companion object {
        private const val PREFS_NAME = "chart_prefs"
        private const val PREFS_KEY_SELECTED = "selected_metrics"
    }
}
