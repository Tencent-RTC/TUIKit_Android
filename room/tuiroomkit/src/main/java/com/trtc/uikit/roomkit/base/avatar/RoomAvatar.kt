package com.trtc.uikit.roomkit.base.avatar

import android.animation.ValueAnimator
import android.graphics.Typeface
import android.content.Context
import androidx.core.content.ContextCompat
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.util.AttributeSet
import android.view.View
import com.bumptech.glide.Glide
import com.bumptech.glide.request.target.CustomTarget
import com.trtc.uikit.roomkit.R
import com.bumptech.glide.request.transition.Transition

class RoomAvatar @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0,
) : View(context, attrs, defStyleAttr) {

    var text: CharSequence? = null
        set(value) {
            field = value
            invalidate()
        }

    var image: Drawable? = null
        set(value) {
            field = value
            invalidate()
        }

    var url: String? = null
        set(value) {
            if (field == value) return
            field = value
            image = null
            loadBitmap(value) { bitmap ->
                if (url == value) {
                    image = bitmap?.let { BitmapDrawable(resources, it) }
                }
            }
        }

    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.DEFAULT_BOLD
        textAlign = Paint.Align.CENTER
    }
    private val clipPath = Path()
    private val matrix = Matrix()

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val defaultSize = (32 * resources.displayMetrics.density).toInt()
        val width = resolveSize(defaultSize, widthMeasureSpec)
        val height = resolveSize(defaultSize, heightMeasureSpec)
        val side = minOf(width, height)
        setMeasuredDimension(side, side)
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        val radius = w / 2f
        canvas.save()
        clipPath.reset()
        clipPath.addCircle(w / 2f, h / 2f, radius, Path.Direction.CW)
        canvas.clipPath(clipPath)

        val drawable = image
        if (drawable != null) {
            val intrinsicW = maxOf(drawable.intrinsicWidth, 1)
            val intrinsicH = maxOf(drawable.intrinsicHeight, 1)
            val scale = maxOf(w / intrinsicW, h / intrinsicH)
            drawable.setBounds(0, 0, intrinsicW, intrinsicH)
            matrix.reset()
            matrix.setScale(scale, scale)
            matrix.postTranslate((w - intrinsicW * scale) / 2f, (h - intrinsicH * scale) / 2f)
            canvas.concat(matrix)
            drawable.draw(canvas)
        } else {
            bgPaint.color = ContextCompat.getColor(context, R.color.roomkit_accent)
            canvas.drawCircle(w / 2f, h / 2f, radius, bgPaint)

            val initial = initial()
            if (initial.isNotEmpty()) {
                textPaint.color = ContextCompat.getColor(context, R.color.roomkit_fg_on_accent)
                textPaint.textSize = fontSize(w)
                val fm = textPaint.fontMetrics
                val baseline = h / 2f - (fm.ascent + fm.descent) / 2f
                canvas.drawText(initial, w / 2f, baseline, textPaint)
            }
        }

        canvas.restore()
    }

    private fun fontSize(sidePx: Float): Float =
        maxOf(sidePx * 0.375f, 10f * resources.displayMetrics.density)

    private fun initial(): String {
        val src = text?.toString()?.trim().orEmpty()
        if (src.isEmpty()) return ""
        val first = src[0]
        return when {
            first.code in 0x4E00..0x9FFF -> first.toString()
            first.isLetter() -> first.uppercase()
            else -> first.toString()
        }
    }

    private fun loadBitmap(url: String?, onLoaded: (Bitmap?) -> Unit) {
        if (url.isNullOrEmpty()) {
            onLoaded(null)
            return
        }
        Glide.with(context.applicationContext)
            .asBitmap()
            .load(url)
            .into(object : CustomTarget<Bitmap>() {
                override fun onResourceReady(resource: Bitmap, transition: Transition<in Bitmap>?) {
                    onLoaded(resource)
                }

                override fun onLoadCleared(placeholder: Drawable?) {
                    onLoaded(null)
                }

                override fun onLoadFailed(errorDrawable: Drawable?) {
                    onLoaded(null)
                }
            })
    }
}

data class RoomParticipantPreview(
    val userID: String,
    val name: String,
    val avatarURL: String,
    val status: RoomAvatarStatusOverlay.Status,
)

class RoomAvatarStatusOverlay(context: Context, private val cornerRadius: Float? = null) : View(context) {
    enum class Status { CALLING, DISCONNECTED }

    var status: Status? = null
        set(value) {
            if (field == value) return
            field = value
            visibility = if (value == null) GONE else VISIBLE
            updateAnimation()
            invalidate()
        }

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val scrim = ContextCompat.getColor(context, R.color.roomkit_bg_on_media)
    private val foreground = ContextCompat.getColor(context, R.color.roomkit_fg_on_media)
    private val phone = ContextCompat.getDrawable(context, R.drawable.roomkit_icon_end_call)?.mutate()?.apply {
        setTint(foreground)
    }
    private var progress = 0f
    private val pulse = ValueAnimator.ofFloat(0f, 1f).apply {
        duration = 1000L
        repeatCount = ValueAnimator.INFINITE
        addUpdateListener {
            progress = it.animatedValue as Float
            invalidate()
        }
    }

    init {
        visibility = GONE
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        updateAnimation()
    }

    override fun onDetachedFromWindow() {
        pulse.cancel()
        super.onDetachedFromWindow()
    }

    override fun onVisibilityChanged(changedView: View, visibility: Int) {
        super.onVisibilityChanged(changedView, visibility)
        updateAnimation()
    }

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        updateAnimation()
    }

    private fun updateAnimation() {
        if (status == Status.CALLING && isAttachedToWindow && isShown && windowVisibility == VISIBLE &&
            (android.os.Build.VERSION.SDK_INT < 26 || ValueAnimator.areAnimatorsEnabled())) {
            if (!pulse.isStarted) pulse.start()
        } else {
            pulse.cancel()
            progress = 0f
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val status = status ?: return
        val side = minOf(width, height).toFloat()
        val x = width / 2f
        val y = height / 2f
        paint.color = scrim
        val radius = cornerRadius ?: side / 2f
        canvas.drawRoundRect(0f, 0f, width.toFloat(), height.toFloat(), radius, radius, paint)
        if (status == Status.CALLING) {
            paint.color = foreground
            for (index in 0..2) {
                val phase = (progress - index / 3f + 1f) % 1f
                paint.alpha = if (pulse.isRunning) (255 * (0.35f + 0.65f * (1f - kotlin.math.abs(phase * 6f - 1f)).coerceAtLeast(0f))).toInt() else 255
                canvas.drawCircle(x + (index - 1) * side / 6, y, side / 20, paint)
            }
        } else {
            val inset = side / 5
            phone?.setBounds(inset.toInt(), inset.toInt(), (width - inset).toInt(), (height - inset).toInt())
            phone?.draw(canvas)
        }
    }
}
