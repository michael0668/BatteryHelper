package com.michael.chargecurve.ui

import android.content.Context
import android.view.MotionEvent
import androidx.core.content.ContextCompat
import com.github.mikephil.charting.charts.LineChart
import com.github.mikephil.charting.components.XAxis
import com.github.mikephil.charting.data.Entry
import com.github.mikephil.charting.data.LineData
import com.github.mikephil.charting.data.LineDataSet
import com.github.mikephil.charting.listener.ChartTouchListener
import com.github.mikephil.charting.listener.OnChartGestureListener
import com.michael.chargecurve.R
import com.michael.chargecurve.data.Sample

/** 单个指标折线图的配置与数据装配辅助类 */
object ChartHelper {

    /** 单张图最多绘制的点数，超出时等间隔抽样以降低绘制开销 */
    private const val MAX_RENDER_POINTS = 600

    /** 初始化折线图基础样式，Y 轴按实际数值自动缩放 */
    fun setup(chart: LineChart, unit: String, onGestureChange: ((Boolean) -> Unit)? = null) {
        chart.description.isEnabled = false
        chart.setTouchEnabled(true)
        chart.setDrawGridBackground(false)
        chart.axisRight.isEnabled = false
        chart.xAxis.position = XAxis.XAxisPosition.BOTTOM
        chart.xAxis.setDrawGridLines(false)
        // 不显示时间轴刻度文字（避免拥挤），时间在点击/滑动节点时由 marker 显示
        chart.xAxis.setDrawLabels(false)
        chart.axisLeft.setLabelCount(4, false)
        chart.legend.isEnabled = false
        chart.setNoDataText("")
        chart.marker = ValueMarkerView(chart.context, unit)

        // 深色主题下坐标轴文字用浅色，否则默认深色文字不可见
        val axisColor = ContextCompat.getColor(chart.context, R.color.text_secondary)
        chart.axisLeft.textColor = axisColor
        chart.xAxis.textColor = axisColor

        // 内置手势：双指缩放/水平拖动查看细节（垂直滑动交给 ScrollView），双击恢复全览
        chart.setDragEnabled(true)
        chart.setDragXEnabled(true)
        chart.setDragYEnabled(false)
        chart.setScaleEnabled(true)
        chart.setScaleXEnabled(true)
        chart.setScaleYEnabled(true)
        chart.setPinchZoom(true)
        chart.setHighlightPerDragEnabled(true)
        chart.setDoubleTapToZoomEnabled(false)
        chart.onChartGestureListener = object : OnChartGestureListener {
            override fun onChartGestureStart(me: MotionEvent?, lastPerformedGesture: ChartTouchListener.ChartGesture?) {
                onGestureChange?.invoke(true)
            }

            override fun onChartGestureEnd(me: MotionEvent?, lastPerformedGesture: ChartTouchListener.ChartGesture?) {
                onGestureChange?.invoke(false)
            }

            override fun onChartLongPressed(me: MotionEvent?) = Unit
            override fun onChartSingleTapped(me: MotionEvent?) = Unit
            override fun onChartFling(me1: MotionEvent?, me2: MotionEvent?, velocityX: Float, velocityY: Float) = Unit
            override fun onChartScale(me: MotionEvent?, scaleX: Float, scaleY: Float) = Unit
            override fun onChartTranslate(me: MotionEvent?, dX: Float, dY: Float) = Unit

            override fun onChartDoubleTapped(me: MotionEvent?) {
                // 双击恢复完整视图
                chart.fitScreen()
            }
        }
    }

    /** 渲染单条曲线，X 轴为相对起点的秒数，节点时间由 marker 换算显示 */
    fun render(chart: LineChart, samples: List<Sample>, metric: Metric, color: Int) {
        val start = samples.firstOrNull()?.timestamp
        if (start == null || samples.isEmpty()) {
            chart.clear()
            return
        }
        // 数据点多时按步长抽样，降低绘制开销（拖动/缩放更流畅）
        val stride = if (samples.size > MAX_RENDER_POINTS) {
            (samples.size + MAX_RENDER_POINTS - 1) / MAX_RENDER_POINTS
        } else {
            1
        }
        val entries = ArrayList<Entry>(samples.size / stride + 2)
        var i = 0
        while (i < samples.size) {
            val s = samples[i]
            entries.add(Entry((s.timestamp - start) / 1000f, metric.extract(s)))
            i += stride
        }
        // 补上最后一个点，避免曲线末端缺失
        val last = samples.last()
        val lastX = (last.timestamp - start) / 1000f
        if (entries.isEmpty() || entries.last().x != lastX) {
            entries.add(Entry(lastX, metric.extract(last)))
        }

        val dataSet = LineDataSet(entries, "").apply {
            this.color = color
            setDrawCircles(false)
            setDrawValues(false)
            lineWidth = 2f
            mode = LineDataSet.Mode.LINEAR
            setDrawFilled(true)
            fillAlpha = 30
            fillColor = color
        }
        // 更新 marker 的起点时间，点击/滑动节点时显示对应时刻
        (chart.marker as? ValueMarkerView)?.startTime = start
        chart.data = LineData(dataSet)
        chart.invalidate()
    }

    fun color(context: Context, metric: Metric): Int =
        ContextCompat.getColor(context, metric.colorRes)
}
