package com.trtc.uikit.roomkit.base.theme

import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.drawable.Drawable

class RoomShadowDrawable(
    color: Int,
    private val cornerRadius: Float,
    blurRadius: Float,
    private val offsetX: Float,
    private val offsetY: Float,
    private val clipToBounds: Boolean = true,
) : Drawable() {

    private val contentInsets = Rect()
    private val shadowRect = RectF()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.color = color
        maskFilter = BlurMaskFilter(blurRadius, BlurMaskFilter.Blur.NORMAL)
    }

    override fun draw(canvas: Canvas) {
        val bounds = bounds
        shadowRect.set(
            bounds.left + contentInsets.left + offsetX,
            bounds.top + contentInsets.top + offsetY,
            bounds.right - contentInsets.right + offsetX,
            bounds.bottom - contentInsets.bottom + offsetY,
        )
        canvas.save()
        if (clipToBounds) canvas.clipRect(bounds)
        canvas.drawRoundRect(shadowRect, cornerRadius, cornerRadius, paint)
        canvas.restore()
    }

    fun setContentInsets(left: Int, top: Int, right: Int, bottom: Int) {
        contentInsets.set(left, top, right, bottom)
        invalidateSelf()
    }

    override fun setAlpha(alpha: Int) {
        paint.alpha = alpha
    }

    override fun setColorFilter(colorFilter: ColorFilter?) {
        paint.colorFilter = colorFilter
    }

    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}
