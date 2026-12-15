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

/** 容量估算图表的节点气泡：显示日期与估算容量 */
class CapacityMarkerView(context: Context) : MarkerView(context, R.layout.marker_value) {

    private val tvValue: TextView = findViewById(R.id.tvMarkerValue)
    private val dateFormat = SimpleDateFormat("MM-dd HH:mm", Locale.getDefault())

    /** 曲线起点的真实时间戳（毫秒） */
    var startTime: Long = 0

    override fun refreshContent(e: Entry, highlight: Highlight) {
        val value = String.format(Locale.US, "%.0f mAh", e.y)
        val text = if (startTime > 0) {
            val date = dateFormat.format(Date(startTime + (e.x * 1000).toLong()))
            "$date · $value"
        } else {
            value
        }
        if (tvValue.text.toString() != text) {
            tvValue.text = text
        }
        super.refreshContent(e, highlight)
    }

    override fun getOffset(): MPPointF {
        return MPPointF(-(width / 2f), -height.toFloat())
    }

    override fun getOffsetForDrawingAtPoint(posX: Float, posY: Float): MPPointF {
        val chartView = chartView
        val viewWidth = chartView?.width ?: width
        val viewHeight = chartView?.height ?: height
        val margin = 4f * resources.displayMetrics.density

        var x = -(width / 2f)
        var y = -height.toFloat() - margin

        if (posX + x < 0f) {
            x = -posX + margin
        } else if (posX + x + width > viewWidth) {
            x = viewWidth - posX - width - margin
        }
        if (posY + y < 0f) {
            y = margin
        }
        if (posY + y + height > viewHeight) {
            y = viewHeight - posY - height - margin
        }
        return MPPointF(x, y)
    }
}
