package com.trtc.uikit.livekit.common.theme

import android.annotation.SuppressLint
import android.content.Context
import android.util.AttributeSet
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.ViewConfiguration
import androidx.constraintlayout.widget.ConstraintLayout
import kotlin.math.abs

open class SwipeCleanScreenView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0,
) : ConstraintLayout(context, attrs, defStyleAttr) {

    protected open val swipeEnabled: Boolean = true
    protected open val consumesDownEvent: Boolean = false

    protected val touchSlop: Int = ViewConfiguration.get(context).scaledTouchSlop
    protected var swipeStartX = 0f
        private set
    protected var swipeStartY = 0f
        private set

    private val swipeThreshold: Float = minOf(
        ScreenUtil.dip2px(54f).toFloat(),
        resources.displayMetrics.widthPixels * 0.14f,
    )
    private var swipeAxis = SwipeAxis.NONE
    private var swipeConsumed = false
    private val gestureDetector = GestureDetector(context, object : GestureDetector.SimpleOnGestureListener() {
        override fun onSingleTapUp(e: MotionEvent): Boolean = false
    })

    protected open fun onSwipeRight(): Boolean = false

    protected open fun onSwipeLeft(): Boolean = false

    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
        if (!swipeEnabled) return super.onInterceptTouchEvent(ev)
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                swipeAxis = SwipeAxis.NONE
                swipeStartX = ev.rawX
                swipeStartY = ev.rawY
                swipeConsumed = false
            }

            MotionEvent.ACTION_MOVE -> {
                if (swipeAxis == SwipeAxis.NONE) {
                    val dx = abs(ev.rawX - swipeStartX)
                    val dy = abs(ev.rawY - swipeStartY)
                    if (maxOf(dx, dy) < touchSlop) return false
                    swipeAxis = when {
                        dx > dy * 1.15f -> SwipeAxis.HORIZONTAL
                        dy > dx * 1.15f -> SwipeAxis.VERTICAL
                        else -> SwipeAxis.NONE
                    }
                }
                if (swipeAxis == SwipeAxis.HORIZONTAL) {
                    parent?.requestDisallowInterceptTouchEvent(true)
                    return true
                }
            }
        }
        return super.onInterceptTouchEvent(ev)
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (!swipeEnabled) return super.onTouchEvent(event)
        gestureDetector.onTouchEvent(event)
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                swipeStartX = event.rawX
                swipeStartY = event.rawY
                swipeAxis = SwipeAxis.NONE
                swipeConsumed = false
                return if (consumesDownEvent) true else super.onTouchEvent(event)
            }

            MotionEvent.ACTION_MOVE -> {
                if (swipeConsumed) return true
                val dx = event.rawX - swipeStartX
                val dy = event.rawY - swipeStartY
                if (swipeAxis == SwipeAxis.NONE) {
                    val absDx = abs(dx)
                    val absDy = abs(dy)
                    if (maxOf(absDx, absDy) < touchSlop) return super.onTouchEvent(event)
                    swipeAxis = when {
                        absDx > absDy * 1.15f -> SwipeAxis.HORIZONTAL
                        absDy > absDx * 1.15f -> SwipeAxis.VERTICAL
                        else -> return super.onTouchEvent(event)
                    }
                }
                if (swipeAxis == SwipeAxis.HORIZONTAL) {
                    parent?.requestDisallowInterceptTouchEvent(true)
                    swipeConsumed = when {
                        dx >= swipeThreshold -> onSwipeRight()
                        dx <= -swipeThreshold -> onSwipeLeft()
                        else -> false
                    }
                    return true
                }
                return super.onTouchEvent(event)
            }

            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                val consumed = swipeConsumed
                swipeAxis = SwipeAxis.NONE
                swipeConsumed = false
                return if (consumed) true else super.onTouchEvent(event)
            }
        }
        return super.onTouchEvent(event)
    }

    private enum class SwipeAxis {
        NONE, HORIZONTAL, VERTICAL
    }
}
