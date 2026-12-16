package com.trtc.uikit.livekit.voicelounge.living.like

import android.animation.AnimatorSet
import android.animation.ObjectAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Shader
import android.view.MotionEvent
import android.view.View
import android.view.animation.PathInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import com.trtc.uikit.livekit.R
import com.trtc.uikit.livekit.voicelounge.dp

internal class VoiceLoungeLikeButton(context: Context, private val interactive: Boolean) : FrameLayout(context) {
    var onLike: (() -> Unit)? = null

    private val pressWrapper = FrameLayout(context)
    private val shadowView = ShadowCircleView(context)
    private val discView = GlassDiscView(context)
    private val iconView = ImageView(context).apply {
        setImageResource(R.drawable.livekit_voicelounge_like_thumb)
        scaleType = ImageView.ScaleType.FIT_XY
    }

    init {
        isClickable = interactive
        isFocusable = interactive
        clipChildren = false
        clipToPadding = false
        pressWrapper.clipChildren = false
        pressWrapper.clipToPadding = false

        val sizePx = dp(SIZE_DP).toInt()
        val iconSizePx = dp(ICON_SIZE_DP).toInt()
        val shadowPx = sizePx + dp(ShadowCircleView.BLEED_DP * 2).toInt()

        addView(pressWrapper, LayoutParams(sizePx, sizePx))
        pressWrapper.addView(shadowView, LayoutParams(shadowPx, shadowPx, android.view.Gravity.CENTER))
        pressWrapper.addView(discView, LayoutParams(sizePx, sizePx))
        discView.addView(
            iconView,
            LayoutParams(iconSizePx, iconSizePx, android.view.Gravity.CENTER),
        )
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (!interactive) return false
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> animateScale(0.88f, 120L)
            MotionEvent.ACTION_UP -> {
                animateScale(1f, 180L)
                performClick()
            }

            MotionEvent.ACTION_CANCEL -> animateScale(1f, 180L)
        }
        return true
    }

    override fun performClick(): Boolean {
        super.performClick()
        pulse()
        onLike?.invoke()
        return true
    }

    fun pulse() {
        val anim = AnimatorSet()
        val sx = ObjectAnimator.ofFloat(iconView, View.SCALE_X, 1f, 1.34f, 0.92f, 1f)
        val sy = ObjectAnimator.ofFloat(iconView, View.SCALE_Y, 1f, 1.34f, 0.92f, 1f)
        sx.duration = 450L
        sy.duration = 450L
        sx.interpolator = PathInterpolator(0.2f, 0.8f, 0.3f, 1f)
        sy.interpolator = PathInterpolator(0.2f, 0.8f, 0.3f, 1f)
        anim.playTogether(sx, sy)
        anim.start()
    }

    fun heartCenter(root: View): FloatArray {
        val buttonLocation = IntArray(2)
        discView.getLocationInWindow(buttonLocation)
        val rootLocation = IntArray(2)
        root.getLocationInWindow(rootLocation)
        val cx = (buttonLocation[0] - rootLocation[0]) + discView.width / 2f
        val cy = (buttonLocation[1] - rootLocation[1]) + discView.height / 2f
        return floatArrayOf(cx, cy)
    }

    private fun animateScale(target: Float, duration: Long) {
        pressWrapper.animate().cancel()
        pressWrapper.animate().scaleX(target).scaleY(target).setDuration(duration).start()
    }

    companion object {
        const val SIZE_DP = 52f
        private const val ICON_SIZE_DP = 24f

        val gradientColors: IntArray = intArrayOf(
            Color.rgb(217, 126, 217),
            Color.rgb(174, 122, 239),
            Color.rgb(130, 152, 239),
        )
    }
}

private class ShadowCircleView(context: Context) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = VoiceLoungeLikeButton.gradientColors[1]
        val shadowColor = 0x8C000000.toInt() or (VoiceLoungeLikeButton.gradientColors[1] and 0x00FFFFFF)
        setShadowLayer(dpF(SHADOW_RADIUS_DP), 0f, dpF(5f), shadowColor)
    }

    init {
        setLayerType(LAYER_TYPE_SOFTWARE, null)
    }

    override fun onDraw(canvas: Canvas) {
        val radius = dpF(VoiceLoungeLikeButton.SIZE_DP) / 2f
        canvas.drawCircle(width / 2f, height / 2f, radius, paint)
    }

    companion object {
        private const val SHADOW_RADIUS_DP = 24f
        const val BLEED_DP = 48f
    }
}

private class GlassDiscView(context: Context) : FrameLayout(context) {
    private val liquidPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val edgePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val glossPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val specularPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(242, 255, 255, 255)
    }
    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = Color.argb(128, 255, 255, 255)
    }
    private val clipPath = Path()

    init {
        setWillNotDraw(false)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        val wf = w.toFloat()
        val hf = h.toFloat()
        liquidPaint.shader = LinearGradient(
            0.15f * wf, 0.1f * hf, 0.85f * wf, 0.95f * hf,
            VoiceLoungeLikeButton.gradientColors,
            floatArrayOf(0f, 0.5f, 1f),
            Shader.TileMode.CLAMP,
        )
        edgePaint.shader = RadialGradient(
            0.5f * wf, 0.5f * hf, 0.75f * wf,
            intArrayOf(Color.TRANSPARENT, Color.argb(71, 0, 0, 0)),
            floatArrayOf(0.55f, 1f),
            Shader.TileMode.CLAMP,
        )
        glossPaint.shader = RadialGradient(
            0.32f * wf, 0.22f * hf, 0.45f * wf,
            intArrayOf(Color.argb(217, 255, 255, 255), Color.TRANSPARENT),
            floatArrayOf(0f, 1f),
            Shader.TileMode.CLAMP,
        )
        borderPaint.strokeWidth = dpF(0.8f)
        clipPath.reset()
        clipPath.addCircle(wf / 2f, hf / 2f, wf / 2f, Path.Direction.CW)
    }

    override fun dispatchDraw(canvas: Canvas) {
        val saved = canvas.save()
        canvas.clipPath(clipPath)
        canvas.drawPaint(liquidPaint)
        canvas.drawPaint(edgePaint)
        canvas.drawPaint(glossPaint)
        val w = width.toFloat()
        val h = height.toFloat()
        val ellipseW = w * 0.2f
        val ellipseH = h * 0.12f
        val ellipseX = w * 0.22f
        val ellipseY = h * 0.17f
        canvas.drawOval(ellipseX, ellipseY, ellipseX + ellipseW, ellipseY + ellipseH, specularPaint)
        canvas.restoreToCount(saved)
        super.dispatchDraw(canvas)
        canvas.drawCircle(w / 2f, h / 2f, w / 2f - borderPaint.strokeWidth / 2f, borderPaint)
    }
}

private fun View.dpF(value: Float): Float = value * resources.displayMetrics.density
