package com.michael.chargecurve.ui

import android.content.Context
import android.view.MotionEvent
import androidx.core.content.ContextCompat
import com.github.mikephil.charting.charts.LineChart
import com.github.mikephil.charting.components.XAxis
import com.github.mikephil.charting.data.Entry
import com.github.mikephil.charting.data.LineData
import com.github.mikephil.charting.data.LineDataSet
import com.github.mikephil.charting.formatter.ValueFormatter
import com.github.mikephil.charting.listener.ChartTouchListener
import com.github.mikephil.charting.listener.OnChartGestureListener
import com.michael.chargecurve.R
import com.michael.chargecurve.data.Sample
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
        // 减少坐标轴标签数量，避免文字挤在一起
        chart.xAxis.labelCount = 4
        chart.xAxis.setAvoidFirstLastClipping(true)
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
            override fun onChartGestureStart(me: MotionEvent?, lastPerformedGesture: ChartTouchListener.ChartGesture?) = Unit
            override fun onChartGestureEnd(me: MotionEvent?, lastPerformedGesture: ChartTouchListener.ChartGesture?) = Unit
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
}

/** 把相对起点的秒数格式化回真实时刻 */
class TimeAxisFormatter(private val startTime: Long) : ValueFormatter() {

    private val fmt = SimpleDateFormat("HH:mm:ss", Locale.getDefault())

    override fun getFormattedValue(value: Float): String {
        return fmt.format(Date(startTime + (value * 1000).toLong()))
    }
}
