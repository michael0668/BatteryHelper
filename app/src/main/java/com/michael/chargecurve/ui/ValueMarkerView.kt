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
        val value = if (unit == "mV") {
            String.format(Locale.US, "%.0f %s", e.y, unit)
        } else {
            String.format(Locale.US, "%.1f %s", e.y, unit)
        }
        val text = if (startTime > 0) {
            val time = timeFormat.format(Date(startTime + (e.x * 1000).toLong()))
            "$time · $value"
        } else {
            value
        }
        // 文本未变化时不重复更新，减少拖动时的布局开销
        if (tvValue.text.toString() != text) {
            tvValue.text = text
        }
        super.refreshContent(e, highlight)
    }

    override fun getOffset(): MPPointF {
        return MPPointF(-(width / 2f), -height.toFloat())
    }

    /**
     * 计算气泡绘制偏移：默认显示在节点上方居中，
     * 靠近图表边缘时自动贴合边界，避免被屏幕遮挡。
     */
    override fun getOffsetForDrawingAtPoint(posX: Float, posY: Float): MPPointF {
        val chartView = chartView
        val viewWidth = chartView?.width ?: width
        val viewHeight = chartView?.height ?: height
        val margin = 4f * resources.displayMetrics.density

        var x = -(width / 2f)
        var y = -height.toFloat() - margin

        // 水平方向：限制在图表可视范围内
        if (posX + x < 0f) {
            x = -posX + margin
        } else if (posX + x + width > viewWidth) {
            x = viewWidth - posX - width - margin
        }

        // 垂直方向：上方空间不足时放到节点下方；下方也不够则限制在范围内
        if (posY + y < 0f) {
            y = margin
        }
        if (posY + y + height > viewHeight) {
            y = viewHeight - posY - height - margin
        }
        return MPPointF(x, y)
    }
}
