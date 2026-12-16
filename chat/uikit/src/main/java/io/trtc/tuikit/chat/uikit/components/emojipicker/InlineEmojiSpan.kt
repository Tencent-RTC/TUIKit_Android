package io.trtc.tuikit.chat.uikit.components.emojipicker
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.drawable.Drawable
import android.text.style.ImageSpan

/**
 * Inline emoji span for message bubbles: the drawable is centered on the text (ascent/descent)
 * and the line metrics are left untouched, so an emoji never enlarges the line height.
 */
internal class InlineEmojiSpan(drawable: Drawable) : ImageSpan(drawable) {

    override fun getSize(paint: Paint, text: CharSequence?, start: Int, end: Int, fm: Paint.FontMetricsInt?): Int {
        if (fm != null) {
            val paintFm = paint.fontMetricsInt
            fm.ascent = paintFm.ascent
            fm.descent = paintFm.descent
            fm.top = paintFm.top
            fm.bottom = paintFm.bottom
        }
        return drawable.bounds.right
    }

    override fun draw(
        canvas: Canvas, text: CharSequence?, start: Int, end: Int,
        x: Float, top: Int, y: Int, bottom: Int, paint: Paint
    ) {
        val drawable = drawable
        val paintFm = paint.fontMetricsInt
        val center = y + (paintFm.ascent + paintFm.descent) / 2
        val transY = center - drawable.bounds.height() / 2
        canvas.save()
        canvas.translate(x, transY.toFloat())
        drawable.draw(canvas)
        canvas.restore()
    }
}
