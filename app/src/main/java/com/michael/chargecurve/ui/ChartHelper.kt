package com.michael.chargecurve.ui

import android.content.Context
import android.view.MotionEvent
import android.view.ViewConfiguration
import androidx.core.content.ContextCompat
import com.github.mikephil.charting.charts.LineChart
import com.github.mikephil.charting.components.XAxis
import com.github.mikephil.charting.data.Entry
import com.github.mikephil.charting.data.LineData
import com.github.mikephil.charting.data.LineDataSet
import com.github.mikephil.charting.formatter.ValueFormatter
import com.michael.chargecurve.R
import com.michael.chargecurve.data.Sample
import kotlin.math.abs
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** 单个指标折线图的配置与数据装配辅助类 */
object ChartHelper {

    /** 初始化折线图基础样式，Y 轴按实际数值自动缩放 */
    fun setup(chart: LineChart, unit: String) {
        chart.description.isEnabled = false
        chart.setTouchEnabled(true)
        chart.setDrawGridBackground(false)
        chart.axisRight.isEnabled = false
        chart.xAxis.position = XAxis.XAxisPosition.BOTTOM
        chart.xAxis.setDrawGridLines(false)
        chart.xAxis.labelCount = 5
        chart.legend.isEnabled = false
        chart.setNoDataText("")
        chart.marker = ValueMarkerView(chart.context, unit)

        // 深色主题下坐标轴文字用浅色，否则默认深色文字不可见
        val axisColor = ContextCompat.getColor(chart.context, R.color.text_secondary)
        chart.axisLeft.textColor = axisColor
        chart.xAxis.textColor = axisColor

        // 关闭内置拖动/缩放，改用自定义触摸：
        // 水平滑动跟随手指显示节点数值，垂直滑动交还父容器滚动
        chart.setDragEnabled(false)
        chart.setScaleEnabled(false)
        chart.setPinchZoom(false)
        setupTouchHighlight(chart)
    }

    /** 渲染单条曲线，X 轴为真实时间（HH:mm:ss） */
    fun render(chart: LineChart, samples: List<Sample>, metric: Metric, color: Int) {
        val start = samples.firstOrNull()?.timestamp
        if (start == null || samples.isEmpty()) {
            chart.clear()
            return
        }
        val entries = samples.map { s ->
            Entry(((s.timestamp - start) / 1000f), metric.extract(s))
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
        chart.xAxis.valueFormatter = TimeAxisFormatter(start)
        chart.data = LineData(dataSet)
        chart.invalidate()
    }

    fun color(context: Context, metric: Metric): Int =
        ContextCompat.getColor(context, metric.colorRes)

    /** 自定义触摸：水平滑动跟随手指显示节点数值，垂直滑动交还父容器滚动 */
    private fun setupTouchHighlight(chart: LineChart) {
        val touchSlop = ViewConfiguration.get(chart.context).scaledTouchSlop
        var downX = 0f
        var downY = 0f
        var horizontal = false
        var lastX = -1f

        chart.setOnTouchListener { v, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = event.x
                    downY = event.y
                    horizontal = false
                    lastX = event.x
                    highlightAt(chart, event.x, event.y)
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    if (!horizontal) {
                        val dx = abs(event.x - downX)
                        val dy = abs(event.y - downY)
                        if (dy > dx * 1.5f && dy > touchSlop) {
                            // 明显垂直：交还 ScrollView 滚动
                            chart.highlightValue(null, true)
                            v.parent.requestDisallowInterceptTouchEvent(false)
                            false
                        } else if (dx > touchSlop) {
                            // 判定为水平：锁定，独占触摸，后续不再判断方向
                            horizontal = true
                            v.parent.requestDisallowInterceptTouchEvent(true)
                        }
                    }
                    if (horizontal) {
                        // 节流：x 变化超过 2px 才重新高亮，避免频繁 invalidate 卡顿
                        if (abs(event.x - lastX) >= 2f) {
                            lastX = event.x
                            highlightAt(chart, event.x, event.y)
                        }
                        true
                    } else {
                        true
                    }
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    v.parent.requestDisallowInterceptTouchEvent(false)
                    chart.highlightValue(null, true)
                    false
                }
                else -> false
            }
        }
    }

    private fun highlightAt(chart: LineChart, x: Float, y: Float) {
        val h = chart.getHighlightByTouchPoint(x, y)
        chart.highlightValue(h, true)
    }
}

/** 把相对起点的秒数格式化回真实时刻 */
class TimeAxisFormatter(private val startTime: Long) : ValueFormatter() {

    private val fmt = SimpleDateFormat("HH:mm:ss", Locale.getDefault())

    override fun getFormattedValue(value: Float): String {
        return fmt.format(Date(startTime + (value * 1000).toLong()))
    }
}
