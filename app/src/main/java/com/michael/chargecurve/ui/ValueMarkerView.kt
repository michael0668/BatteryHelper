package com.michael.chargecurve.ui

import android.content.Context
import android.widget.TextView
import com.github.mikephil.charting.components.MarkerView
import com.github.mikephil.charting.data.Entry
import com.github.mikephil.charting.highlight.Highlight
import com.github.mikephil.charting.utils.MPPointF
import com.michael.chargecurve.R
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 触摸图表时显示当前节点时间与数值的气泡，附带单位。
 */
class ValueMarkerView(context: Context, private val unit: String) :
    MarkerView(context, R.layout.marker_value) {

    private val tvValue: TextView = findViewById(R.id.tvMarkerValue)
    private val timeFormat = SimpleDateFormat("HH:mm:ss", Locale.getDefault())

    /** 曲线起点的真实时间戳（毫秒），用于把 X 轴相对秒数换算成时刻 */
    var startTime: Long = 0

    override fun refreshContent(e: Entry, highlight: Highlight) {
        val value = String.format(Locale.US, "%.1f %s", e.y, unit)
        tvValue.text = if (startTime > 0) {
            val time = timeFormat.format(Date(startTime + (e.x * 1000).toLong()))
            "$time · $value"
        } else {
            value
        }
        super.refreshContent(e, highlight)
    }

    override fun getOffset(): MPPointF {
        return MPPointF(-(width / 2f), -height.toFloat())
    }
}
