package com.michael.chargecurve.ui

import android.content.Context
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.widget.LinearLayout
import kotlin.math.abs

/**
 * 支持在"非图表区域"左右滑动触发回调的容器。
 * 图表区域内的滑动（用于显示曲线数值）不会触发切换。
 */
class SwipeSwitchLayout @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : LinearLayout(context, attrs) {

    var onSwipeLeft: (() -> Unit)? = null
    var onSwipeRight: (() -> Unit)? = null
    var chartViews: List<View> = emptyList()

    private var downX = 0f
    private var downY = 0f
    private var onChart = false
    private val slop = ViewConfiguration.get(context).scaledTouchSlop

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = event.x
                downY = event.y
                onChart = chartViews.any { isPointInView(it, event.x, event.y) }
            }
            MotionEvent.ACTION_MOVE -> {
                if (!onChart) {
                    val dx = event.x - downX
                    val dy = event.y - downY
                    if (abs(dx) > abs(dy) && abs(dx) > slop * 4) {
                        if (dx < 0) onSwipeLeft?.invoke() else onSwipeRight?.invoke()
                        // 触发后重置起点，避免一次滑动重复触发
                        downX = event.x
                        downY = event.y
                    }
                }
            }
            MotionEvent.ACTION_UP -> {
                val dx = event.x - downX
                val dy = event.y - downY
                if (!onChart && abs(dx) > abs(dy) && abs(dx) > slop * 4) {
                    if (dx < 0) onSwipeLeft?.invoke() else onSwipeRight?.invoke()
                }
            }
        }
        return super.dispatchTouchEvent(event)
    }

    private fun isPointInView(view: View, x: Float, y: Float): Boolean {
        val viewLoc = IntArray(2)
        view.getLocationInWindow(viewLoc)
        val rootLoc = IntArray(2)
        getLocationInWindow(rootLoc)
        val vx = viewLoc[0] - rootLoc[0]
        val vy = viewLoc[1] - rootLoc[1]
        return x >= vx && x <= vx + view.width && y >= vy && y <= vy + view.height
    }
}
