package com.michael.chargecurve.ui

import android.content.Context
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.ViewConfiguration
import com.github.mikephil.charting.charts.LineChart
import kotlin.math.abs

/**
 * 自定义 LineChart：水平滑动或双指缩放时通知父容器不要拦截触摸事件，
 * 避免外层 ScrollView 抢走事件导致拖动"断触"；竖直滑动仍交还父容器滚动。
 */
class ChartLineChart @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : LineChart(context, attrs, defStyleAttr) {

    private var downX = 0f
    private var downY = 0f
    private var directionDecided = false
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = event.x
                downY = event.y
                directionDecided = false
            }
            MotionEvent.ACTION_POINTER_DOWN -> {
                // 双指缩放：始终独占触摸，避免父容器拦截
                directionDecided = true
                parent?.requestDisallowInterceptTouchEvent(true)
            }
            MotionEvent.ACTION_MOVE -> {
                if (!directionDecided) {
                    val dx = abs(event.x - downX)
                    val dy = abs(event.y - downY)
                    if (dx > touchSlop || dy > touchSlop) {
                        directionDecided = true
                        if (dx > dy) {
                            // 判定为水平滑动：独占事件，父容器不再拦截
                            parent?.requestDisallowInterceptTouchEvent(true)
                        }
                    }
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                parent?.requestDisallowInterceptTouchEvent(false)
            }
        }
        return super.dispatchTouchEvent(event)
    }
}
