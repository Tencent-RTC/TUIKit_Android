package io.trtc.tuikit.chat.uikit.components.messagelist.adapter
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.drawable.Drawable

// 微信风格气泡：圆角矩形 + 朝向头像一侧的小三角（Ardot 02-01 #267:36，5.7x11，距顶 12.5）
internal class ChatBubbleDrawable(
    color: Int,
    private val cornerRadius: Float,
    private val tailWidth: Float,
    private val tailHeight: Float,
    private val tailTop: Float,
    private val tailOnLeft: Boolean
) : Drawable() {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        this.color = color
    }
    private val bodyRect = RectF()
    private val tailPath = Path()

    override fun draw(canvas: Canvas) {
        val b = bounds
        if (b.isEmpty) {
            return
        }
        if (tailOnLeft) {
            bodyRect.set(b.left + tailWidth, b.top.toFloat(), b.right.toFloat(), b.bottom.toFloat())
        } else {
            bodyRect.set(b.left.toFloat(), b.top.toFloat(), b.right - tailWidth, b.bottom.toFloat())
        }
        canvas.drawRoundRect(bodyRect, cornerRadius, cornerRadius, paint)
        val top = b.top + tailTop
        if (top + tailHeight > b.bottom) {
            return
        }
        val middle = top + tailHeight / 2f
        val tipRound = tailWidth / 6f
        tailPath.reset()
        if (tailOnLeft) {
            val edge = bodyRect.left + 1f
            val tipX = b.left.toFloat()
            tailPath.moveTo(edge, top)
            tailPath.lineTo(tipX + tipRound, middle - tipRound)
            tailPath.quadTo(tipX, middle, tipX + tipRound, middle + tipRound)
            tailPath.lineTo(edge, top + tailHeight)
        } else {
            val edge = bodyRect.right - 1f
            val tipX = b.right.toFloat()
            tailPath.moveTo(edge, top)
            tailPath.lineTo(tipX - tipRound, middle - tipRound)
            tailPath.quadTo(tipX, middle, tipX - tipRound, middle + tipRound)
            tailPath.lineTo(edge, top + tailHeight)
        }
        tailPath.close()
        canvas.drawPath(tailPath, paint)
    }

    override fun setAlpha(alpha: Int) {
        paint.alpha = alpha
        invalidateSelf()
    }

    override fun setColorFilter(colorFilter: ColorFilter?) {
        paint.colorFilter = colorFilter
        invalidateSelf()
    }

    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}
