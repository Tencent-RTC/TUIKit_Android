package com.trtc.uikit.roomkit.base.theme

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import androidx.core.content.ContextCompat
import com.trtc.uikit.roomkit.R
import com.trtc.uikit.roomkit.base.util.dp
import com.trtc.uikit.roomkit.base.util.dpF
import kotlin.math.roundToInt

class RoomSlider @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0,
) : View(context, attrs, defStyleAttr) {

    var value: Int = 0
        set(value) {
            val next = value.coerceIn(min, max)
            if (field == next) return
            field = next
            invalidate()
        }

    var min: Int = 0
        set(value) {
            field = value
            this.value = this.value
        }

    var max: Int = DEFAULT_MAX
        set(value) {
            field = value
            this.value = this.value
        }

    var onProgressChanged: ((Int) -> Unit)? = null

    private val trackHeight = context.dpF(TRACK_HEIGHT_DP.toFloat())
    private val thumbDiameter = context.dpF(THUMB_DIAMETER_DP.toFloat())
    private val thumbStrokeWidth = context.dpF(THUMB_STROKE_WIDTH_DP.toFloat())
    private val trackRect = RectF()
    private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val trackFillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val thumbPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val thumbStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var isDragging = false

    init {
        setLayerType(LAYER_TYPE_SOFTWARE, null)
        thumbStrokePaint.style = Paint.Style.STROKE
        thumbStrokePaint.strokeWidth = thumbStrokeWidth
        applyTheme()
        setEnabled(isEnabled)
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        RoomTheme.bind(this, ::applyTheme)
    }

    private fun applyTheme() {
        trackPaint.color = ContextCompat.getColor(context, R.color.roomkit_bg_surface_2)
        trackFillPaint.color = ContextCompat.getColor(context, R.color.roomkit_accent)
        thumbPaint.color = ContextCompat.getColor(context, R.color.roomkit_bg_raised)
        thumbPaint.setShadowLayer(
            context.dpF(THUMB_SHADOW_BLUR_DP.toFloat()),
            0f,
            context.dpF(THUMB_SHADOW_OFFSET_Y_DP.toFloat()),
            ContextCompat.getColor(context, R.color.roomkit_slider_thumb_shadow),
        )
        thumbStrokePaint.color = ContextCompat.getColor(context, R.color.roomkit_accent)
        invalidate()
    }

    override fun setEnabled(enabled: Boolean) {
        super.setEnabled(enabled)
        alpha = if (enabled) 1f else DISABLED_ALPHA
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        setMeasuredDimension(
            getDefaultSize(suggestedMinimumWidth, widthMeasureSpec),
            resolveSize(context.dp(HEIGHT_DP), heightMeasureSpec),
        )
    }

    override fun onDraw(canvas: Canvas) {
        val trackWidth = width - paddingLeft - paddingRight
        if (trackWidth <= 0) return
        val centerY = paddingTop + (height - paddingTop - paddingBottom) / 2f
        val fraction = (value - min).toFloat() / (max - min)
        trackRect.set(
            paddingLeft.toFloat(),
            centerY - trackHeight / 2f,
            (paddingLeft + trackWidth).toFloat(),
            centerY + trackHeight / 2f,
        )
        val radius = trackHeight / 2f
        canvas.drawRoundRect(trackRect, radius, radius, trackPaint)
        canvas.save()
        canvas.clipRect(paddingLeft.toFloat(), 0f, paddingLeft + trackWidth * fraction, height.toFloat())
        canvas.drawRoundRect(trackRect, radius, radius, trackFillPaint)
        canvas.restore()

        val thumbCenterX = paddingLeft + thumbDiameter / 2f + (trackWidth - thumbDiameter) * fraction
        val thumbRadius = thumbDiameter / 2f * if (isDragging) DRAGGING_SCALE else 1f
        canvas.drawCircle(thumbCenterX, centerY, thumbRadius, thumbPaint)
        canvas.drawCircle(thumbCenterX, centerY, thumbRadius - thumbStrokeWidth / 2f, thumbStrokePaint)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                isDragging = true
                parent?.requestDisallowInterceptTouchEvent(true)
                updateValue(event.x)
            }

            MotionEvent.ACTION_MOVE -> updateValue(event.x)

            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                isDragging = false
                invalidate()
            }
        }
        return true
    }

    private fun updateValue(touchX: Float) {
        val travel = width - paddingLeft - paddingRight - thumbDiameter
        if (travel <= 0f) return
        val fraction = ((touchX - paddingLeft - thumbDiameter / 2f) / travel).coerceIn(0f, 1f)
        val next = (min + fraction * (max - min)).roundToInt()
        if (value == next) return
        value = next
        onProgressChanged?.invoke(value)
    }

    private companion object {
        const val DEFAULT_MAX = 100
        const val HEIGHT_DP = 20
        const val TRACK_HEIGHT_DP = 4
        const val THUMB_DIAMETER_DP = 16
        const val THUMB_STROKE_WIDTH_DP = 2
        const val THUMB_SHADOW_BLUR_DP = 3
        const val THUMB_SHADOW_OFFSET_Y_DP = 2
        const val DRAGGING_SCALE = 1.1f
        const val DISABLED_ALPHA = 0.45f
    }
}
