package com.michael.chargecurve.ui

import android.content.Context
import android.widget.TextView
import com.github.mikephil.charting.components.MarkerView
import com.github.mikephil.charting.data.Entry
import com.github.mikephil.charting.highlight.Highlight
import com.github.mikephil.charting.utils.MPPointF
import com.michael.chargecurve.R
import java.util.Locale

/**
 * 触摸图表时显示当前节点数值的气泡，附带单位。
 */
class ValueMarkerView(context: Context, private val unit: String) :
    MarkerView(context, R.layout.marker_value) {

    private val tvValue: TextView = findViewById(R.id.tvMarkerValue)

    override fun refreshContent(e: Entry, highlight: Highlight) {
        tvValue.text = String.format(Locale.US, "%.1f %s", e.y, unit)
        super.refreshContent(e, highlight)
    }

    override fun getOffset(): MPPointF {
        return MPPointF(-(width / 2f), -height.toFloat())
    }
}
