package io.trtc.tuikit.chat.uikit.components.room

import android.content.Context
import android.graphics.PixelFormat
import android.graphics.Rect
import android.hardware.display.DisplayManager
import android.os.Build
import android.provider.Settings
import android.util.DisplayMetrics
import android.view.Display
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowInsets
import android.view.WindowManager
import kotlin.math.roundToInt

internal class ChatMeetingOverlay internal constructor(
    private val context: Context,
    startedAt: Long,
    initialPosition: ChatMeetingFloatingView.Position,
    onRestore: () -> Unit,
    private val onPositionChanged: (ChatMeetingFloatingView.Position) -> Unit,
) {
    private val windowContext = createWindowContext(context)
    private val windowManager = windowContext.getSystemService(WindowManager::class.java)
    private val floating = ChatMeetingFloatingView(windowContext, startedAt, View.OnTouchListener(::onTouch), onRestore)
    private val slop = ViewConfiguration.get(windowContext).scaledTouchSlop
    private val margin = (8 * windowContext.resources.displayMetrics.density).roundToInt()
    private val params = createLayoutParams()
    private var downX = 0f
    private var downY = 0f
    private var originX = 0
    private var originY = 0
    private var dragging = false

    internal val isShowing: Boolean get() = floating.isAttachedToWindow && floating.windowVisibility == View.VISIBLE

    init {
        val bounds = availableBounds()
        params.x = bounds.left + (bounds.width() * initialPosition.horizontal).roundToInt()
        params.y = bounds.top + (bounds.height() * initialPosition.vertical).roundToInt()
        floating.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
            if (floating.isAttachedToWindow) {
                val available = availableBounds()
                if (params.x !in available.left..available.right || params.y !in available.top..available.bottom) {
                    move(params.x, params.y)
                }
            }
        }
    }

    internal fun show(): Boolean {
        val manager = windowManager ?: return false
        if (!canShow(context)) return false
        return try {
            manager.addView(floating, params)
            true
        } catch (_: RuntimeException) {
            dismiss()
            false
        }
    }

    internal fun dismiss() {
        if (floating.parent != null) runCatching { windowManager?.removeViewImmediate(floating) }
    }

    private fun onTouch(view: View, event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                dragging = false
                downX = event.rawX
                downY = event.rawY
                originX = params.x
                originY = params.y
            }
            MotionEvent.ACTION_MOVE -> {
                val dx = event.rawX - downX
                val dy = event.rawY - downY
                if (!dragging && (kotlin.math.abs(dx) > slop || kotlin.math.abs(dy) > slop)) dragging = true
                if (dragging) move(originX + dx.roundToInt(), originY + dy.roundToInt())
            }
            MotionEvent.ACTION_UP -> if (dragging) dock() else view.performClick()
            MotionEvent.ACTION_CANCEL -> if (dragging) dock()
        }
        return true
    }

    private fun move(x: Int, y: Int) {
        val bounds = availableBounds()
        params.x = x.coerceIn(bounds.left, bounds.right)
        params.y = y.coerceIn(bounds.top, bounds.bottom)
        runCatching { windowManager?.updateViewLayout(floating, params) }.onFailure { dismiss() }
    }

    private fun dock() {
        val bounds = availableBounds()
        val right = params.x >= bounds.centerX()
        move(if (right) bounds.right else bounds.left, params.y)
        val vertical = if (bounds.height() > 0) (params.y - bounds.top).toFloat() / bounds.height() else 0f
        onPositionChanged(ChatMeetingFloatingView.Position(if (right) 1f else 0f, vertical))
    }

    @Suppress("DEPRECATION")
    private fun availableBounds(): Rect {
        val manager = windowManager ?: return Rect()
        val screen = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val metrics = manager.currentWindowMetrics
            val insets = metrics.windowInsets.getInsetsIgnoringVisibility(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
            Rect(metrics.bounds).apply { inset(insets.left, insets.top, insets.right, insets.bottom) }
        } else {
            val metrics = DisplayMetrics()
            manager.defaultDisplay.getMetrics(metrics)
            Rect(0, 0, metrics.widthPixels, metrics.heightPixels)
        }
        val left = screen.left + margin
        val top = screen.top + margin
        return Rect(left, top, (screen.right - params.width - margin).coerceAtLeast(left),
            (screen.bottom - params.height - margin).coerceAtLeast(top))
    }

    private fun createLayoutParams(): WindowManager.LayoutParams = WindowManager.LayoutParams(
        floating.cardWidth + margin, floating.cardHeight + margin, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN, PixelFormat.TRANSLUCENT,
    ).apply { gravity = Gravity.TOP or Gravity.LEFT }

    internal companion object {
        internal fun canShow(context: Context): Boolean =
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && Settings.canDrawOverlays(context)

        private fun createWindowContext(context: Context): Context {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return context
            val display = context.getSystemService(DisplayManager::class.java)?.getDisplay(Display.DEFAULT_DISPLAY)
                ?: return context
            return context.createDisplayContext(display)
                .createWindowContext(WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, null)
        }
    }
}
