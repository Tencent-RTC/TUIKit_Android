package io.trtc.tuikit.chat.uikit.components.widgets

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import androidx.annotation.ColorInt
import androidx.annotation.DrawableRes
import com.tencent.imsdk.v2.V2TIMManager
import io.trtc.tuikit.atomicx.R
import io.trtc.tuikit.chat.uikit.components.common.theme.ChatMetrics
import io.trtc.tuikit.chat.uikit.components.common.theme.ChatThemeState
import io.trtc.tuikit.chat.uikit.components.common.theme.ChatThemeStore
import io.trtc.tuikit.chat.uikit.components.common.theme.applyChatFont
import org.json.JSONObject

private const val ATOMIC_EVENT_ID = 100011
private const val FRAMEWORK_NAME = "AtomicXCore"
private const val TOAST_RADIUS = 12
private const val TOAST_ICON_SIZE_DP = 16

object ChatToast {

    enum class Style {
        TEXT,
        INFO,
        HELP,
        LOADING,
        SUCCESS,
        WARNING,
        ERROR
    }

    enum class Position {
        TOP,
        CENTER,
        BOTTOM
    }

    enum class Duration(val value: Int) {
        SHORT(Toast.LENGTH_SHORT),
        LONG(Toast.LENGTH_LONG)
    }

    private val mainHandler = Handler(Looper.getMainLooper())
    private var pendingTask: Runnable? = null

    fun show(
        context: Context,
        text: String,
        style: Style = Style.TEXT,
        position: Position = Position.CENTER,
        @DrawableRes customIcon: Int? = null,
        duration: Duration = Duration.SHORT,
        code: Int? = null,
        extensionInfo: Map<String, Any>? = null
    ) {
        if (text.isBlank()) return

        pendingTask?.let {
            mainHandler.removeCallbacks(it)
            pendingTask = null
        }

        val appContext = context.applicationContext

        val task = object : Runnable {
            override fun run() {
                executeRealShow(appContext, text, style, position, customIcon, duration)
                if (code != null) {
                    reportAtomicEvent(code, text, extensionInfo)
                }
                if (pendingTask === this) {
                    pendingTask = null
                }
            }
        }
        pendingTask = task
        if (Looper.myLooper() == Looper.getMainLooper()) {
            task.run()
        } else {
            mainHandler.post(task)
        }
    }

    private fun executeRealShow(
        appContext: Context,
        text: String,
        style: Style,
        position: Position,
        @DrawableRes customIcon: Int?,
        duration: Duration,
    ) {
        val tokens = ChatThemeStore.shared(appContext).themeState.value

        val layout = LayoutInflater.from(appContext).inflate(R.layout.layout_atomic_toast, null)
        val toast = Toast(appContext)

        @Suppress("DEPRECATION")
        toast.view = layout

        applyDesignTokens(appContext, layout, text, style, customIcon, tokens)

        toast.apply {
            this.duration = duration.value
            val gravity = when (position) {
                Position.TOP -> Gravity.TOP or Gravity.CENTER_HORIZONTAL
                Position.CENTER -> Gravity.CENTER
                Position.BOTTOM -> Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            }
            val yOffset = appContext.resources.getDimension(R.dimen.spacing_20).toInt()
            setGravity(gravity, 0, if (position == Position.CENTER) 0 else yOffset)
            show()
        }
    }

    @SuppressLint("SetTextI18n")
    private fun applyDesignTokens(
        context: Context,
        container: View,
        text: String,
        style: Style,
        @DrawableRes customIcon: Int?,
        tokens: ChatThemeState
    ) {
        val iconView = container.findViewById<ImageView>(R.id.image_icon)
        val textView = container.findViewById<TextView>(R.id.text_toast)

        val backgroundDrawable = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = ChatMetrics.pxF(TOAST_RADIUS)
            setColor(tokens.colors.toastColorDefault)
        }

        container.background = backgroundDrawable

        textView.text = text
        textView.setTextColor(tokens.colors.textColorButton)
        textView.applyChatFont(tokens.fonts.action)

        iconView.visibility = View.GONE
        if (customIcon != null) {
            iconView.visibility = View.VISIBLE
            iconView.setImageResource(customIcon)
        } else if (style == Style.ERROR) {
            iconView.visibility = View.VISIBLE
            iconView.setImageDrawable(
                ErrorToastIconDrawable(
                    circleColor = tokens.colors.textColorError,
                    markColor = tokens.colors.textColorButton,
                    intrinsicSizePx = ChatMetrics.px(TOAST_ICON_SIZE_DP)
                )
            )
        } else {
            val iconRes = resolveIconRes(style)
            if (iconRes != null) {
                iconView.visibility = View.VISIBLE
                iconView.setImageResource(iconRes)
            }
        }
    }

    @DrawableRes
    private fun resolveIconRes(style: Style): Int? {
        return when (style) {
            Style.INFO -> R.drawable.ic_atomic_toast_info
            Style.HELP -> R.drawable.ic_atomic_toast_help
            Style.SUCCESS -> R.drawable.ic_atomic_toast_success
            Style.WARNING -> R.drawable.ic_atomic_toast_warning
            Style.LOADING -> R.drawable.ic_atomic_toast_loading
            else -> null
        }
    }

    private fun reportAtomicEvent(code: Int, message: String?, extensionInfo: Map<String, Any>?) {
        val params = JSONObject().apply {
            put("event_id", ATOMIC_EVENT_ID)
            put("event_code", code)
            put("event_message", message)
            put("more_message", FRAMEWORK_NAME)
            put("extension_message", extensionInfo)
        }.toString()
        V2TIMManager.getInstance().callExperimentalAPI("reportRoomEngineEvent", params, null)
    }

    private class ErrorToastIconDrawable(
        @ColorInt circleColor: Int,
        @ColorInt markColor: Int,
        private val intrinsicSizePx: Int
    ) : Drawable() {

        private val circlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            color = circleColor
        }

        private val markPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            color = markColor
        }

        private val barRect = RectF()

        override fun getIntrinsicWidth(): Int = intrinsicSizePx

        override fun getIntrinsicHeight(): Int = intrinsicSizePx

        override fun draw(canvas: Canvas) {
            val size = minOf(bounds.width(), bounds.height()).toFloat()
            if (size <= 0f) return
            val left = bounds.left + (bounds.width() - size) / 2f
            val top = bounds.top + (bounds.height() - size) / 2f
            val cx = left + size / 2f
            val cy = top + size / 2f
            canvas.drawCircle(cx, cy, size / 2f, circlePaint)

            val barWidth = size * 0.125f
            val barHeight = size * 0.36f
            val barRadius = barWidth / 2f
            val barTop = top + size * 0.21f
            barRect.set(cx - barWidth / 2f, barTop, cx + barWidth / 2f, barTop + barHeight)
            canvas.drawRoundRect(barRect, barRadius, barRadius, markPaint)

            val dotRadius = size * 0.07f
            val dotCenterY = top + size * 0.72f
            canvas.drawCircle(cx, dotCenterY, dotRadius, markPaint)
        }

        override fun setAlpha(alpha: Int) {
            circlePaint.alpha = alpha
            markPaint.alpha = alpha
        }

        override fun setColorFilter(colorFilter: ColorFilter?) {
            circlePaint.colorFilter = colorFilter
            markPaint.colorFilter = colorFilter
        }

        @Deprecated("Deprecated in Java")
        override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
    }
}