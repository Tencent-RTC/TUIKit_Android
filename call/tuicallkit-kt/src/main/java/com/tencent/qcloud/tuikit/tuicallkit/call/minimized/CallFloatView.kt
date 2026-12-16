package com.tencent.qcloud.tuikit.tuicallkit.call.minimized

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.graphics.Outline
import android.graphics.drawable.GradientDrawable
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewOutlineProvider
import android.widget.FrameLayout
import com.tencent.qcloud.tuikit.tuicallkit.call.CallKitAssets
import com.tencent.qcloud.tuikit.tuicallkit.common.dp
import io.trtc.tuikit.atomicxcore.api.view.CallCoreView
import io.trtc.tuikit.atomicxcore.api.view.CallLayoutTemplate
import kotlin.math.abs

internal class CallFloatView(context: Context, avatars: Map<String, String>) : FrameLayout(context) {

    val coreView = CallCoreView(context)
    var onTap: (() -> Unit)? = null
    var onDragStart: (() -> Unit)? = null
    var onDrag: ((Int, Int) -> Unit)? = null
    var onDragEnd: (() -> Unit)? = null

    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
    private var downRawX = 0f
    private var downRawY = 0f
    private var lastRawX = 0f
    private var lastRawY = 0f
    private var dragging = false

    init {
        val radius = CORNER_RADIUS_DP.dp(context).toFloat()
        background = GradientDrawable().apply {
            setColor(Color.BLACK)
            cornerRadius = radius
        }
        outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(view: View, outline: Outline) {
                outline.setRoundRect(0, 0, view.width, view.height, radius)
            }
        }
        clipToOutline = true
        keepScreenOn = true

        val volumeIcons = CallKitAssets.volumeIconPaths()
        if (volumeIcons.isNotEmpty()) {
            coreView.setVolumeLevelIcons(volumeIcons)
        }
        coreView.setParticipantAvatars(avatars)
        coreView.setLayoutTemplate(CallLayoutTemplate.Pip)
        addView(coreView, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
    }

    override fun onInterceptTouchEvent(event: MotionEvent): Boolean = true

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downRawX = event.rawX
                downRawY = event.rawY
                lastRawX = event.rawX
                lastRawY = event.rawY
                dragging = false
                onDragStart?.invoke()
            }

            MotionEvent.ACTION_MOVE -> {
                if (!dragging && (abs(event.rawX - downRawX) > touchSlop || abs(event.rawY - downRawY) > touchSlop)) {
                    dragging = true
                }
                if (dragging) {
                    onDrag?.invoke((event.rawX - lastRawX).toInt(), (event.rawY - lastRawY).toInt())
                    lastRawX = event.rawX
                    lastRawY = event.rawY
                }
            }

            MotionEvent.ACTION_UP -> {
                performClick()
                if (dragging) onDragEnd?.invoke() else onTap?.invoke()
                dragging = false
            }

            MotionEvent.ACTION_CANCEL -> {
                onDragEnd?.invoke()
                dragging = false
            }
        }
        return true
    }

    companion object {
        const val WIDTH_DP = 92
        const val HEIGHT_DP = 164
        private const val CORNER_RADIUS_DP = 12
    }
}
