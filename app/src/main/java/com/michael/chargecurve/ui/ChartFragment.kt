package com.michael.chargecurve.ui

import android.os.Bundle
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.ViewConfiguration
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
import kotlin.math.abs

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
    private val chips = mutableListOf<Chip>()
    private var updatingChips = false
    private var lastRenderTime = 0L
    private var gestureActive = false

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
            ChartHelper.setup(s.chart, metric.unit) { active ->
                gestureActive = active
            }
        }

        // 指标多选 chips（从统一配置恢复）
        selectedMetrics.clear()
        selectedMetrics.addAll(ChartPrefs.loadSelection(requireContext()))
        Metric.values().forEach { metric ->
            val chip = Chip(requireContext()).apply {
                id = View.generateViewId()
                text = getString(metric.labelRes)
                isCheckable = true
                isChecked = metric in selectedMetrics
                setOnCheckedChangeListener { _, checked ->
                    if (updatingChips) return@setOnCheckedChangeListener
                    if (checked) selectedMetrics.add(metric) else selectedMetrics.remove(metric)
                    ChartPrefs.saveSelection(requireContext(), selectedMetrics)
                    render()
                }
            }
            chips.add(chip)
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

        // 根据当前是否充电自动选择充电/放电曲线（select 会触发 onTabSelected 完成订阅）
        val defaultTab = if (ChargeMonitorService.isCharging.value) 0 else 1
        binding.chartTabs.getTabAt(defaultTab)?.select()

        // 充电状态变化时自动跟随切换
        viewLifecycleOwner.lifecycleScope.launch {
            ChargeMonitorService.isCharging.collect { charging ->
                val target = if (charging) 0 else 1
                if (binding.chartTabs.selectedTabPosition != target) {
                    binding.chartTabs.getTabAt(target)?.select()
                }
            }
        }

        // 非曲线图区域左右滑动切换充电/放电
        setupSwipeSwitch()
    }

    /** 非曲线图区域左右滑动切换充电/放电 */
    private fun setupSwipeSwitch() {
        binding.root.chartViews = listOf(
            binding.chartPower, binding.chartVoltage, binding.chartCurrent,
            binding.chartTemp, binding.chartCapacity
        )
        binding.root.onSwipeLeft = { switchTab(1) }   // 左滑 → 放电
        binding.root.onSwipeRight = { switchTab(0) }  // 右滑 → 充电
    }

    private fun switchTab(target: Int) {
        if (binding.chartTabs.selectedTabPosition != target) {
            binding.chartTabs.getTabAt(target)?.select()
        }
    }

    private fun subscribeBuffer() {
        bufferJob?.cancel()
        val flow = if (isCharge) ChargeMonitorService.chargeBuffer else ChargeMonitorService.dischargeBuffer
        samples = flow.value
        lastRenderTime = System.currentTimeMillis()
        render()
        bufferJob = viewLifecycleOwner.lifecycleScope.launch {
            flow.collect {
                samples = it
                // 拖动/缩放交互中暂停定时重绘，保证滑动顺畅；松手后下一轮立即补上
                if (gestureActive) return@collect
                // 数据点较多时控制刷新频率，避免频繁重建图表卡顿
                val now = System.currentTimeMillis()
                if (now - lastRenderTime >= 2000) {
                    lastRenderTime = now
                    render()
                }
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

    override fun onHiddenChanged(hidden: Boolean) {
        super.onHiddenChanged(hidden)
        if (!hidden) {
            reloadSelection()
            // 显示时根据当前充电状态重新选择对应曲线（充电/放电）
            val target = if (ChargeMonitorService.isCharging.value) 0 else 1
            if (binding.chartTabs.selectedTabPosition != target) {
                binding.chartTabs.getTabAt(target)?.select()
            } else {
                // 未切换 tab 时手动恢复订阅
                subscribeBuffer()
            }
        } else {
            // 页面不可见时暂停订阅与渲染，省电
            bufferJob?.cancel()
            bufferJob = null
        }
    }

    /** 重新从统一配置加载筛选并刷新 chips（其它页面修改筛选后同步） */
    private fun reloadSelection() {
        updatingChips = true
        selectedMetrics.clear()
        selectedMetrics.addAll(ChartPrefs.loadSelection(requireContext()))
        chips.forEachIndexed { i, chip ->
            chip.isChecked = Metric.values()[i] in selectedMetrics
        }
        updatingChips = false
        render()
    }

    override fun onDestroyView() {
        super.onDestroyView()
        bufferJob?.cancel()
        _binding = null
    }
}
