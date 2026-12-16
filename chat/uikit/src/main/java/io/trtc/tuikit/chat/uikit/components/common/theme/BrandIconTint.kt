package io.trtc.tuikit.chat.uikit.components.common.theme

import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import androidx.annotation.ColorInt
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Duotone icons (brand-colored shape + white glyph) cannot be tinted as a single-color template without
 * losing the glyph. This recolors every non-white pixel to [color] and keeps white (including the white part
 * of anti-aliased edges), so the brand part follows a custom primary color.
 */
object BrandIconTint {
    fun tintKeepingWhite(resources: Resources, drawable: Drawable, @ColorInt color: Int, widthPx: Int, heightPx: Int): Drawable {
        if (widthPx <= 0 || heightPx <= 0) return drawable
        val bitmap = Bitmap.createBitmap(widthPx, heightPx, Bitmap.Config.ARGB_8888)
        val source = drawable.constantState?.newDrawable(resources)?.mutate() ?: drawable.mutate()
        source.setBounds(0, 0, widthPx, heightPx)
        source.draw(Canvas(bitmap))
        val pixels = IntArray(widthPx * heightPx)
        bitmap.getPixels(pixels, 0, widthPx, 0, 0, widthPx, heightPx)
        val targetRed = Color.red(color)
        val targetGreen = Color.green(color)
        val targetBlue = Color.blue(color)
        for (index in pixels.indices) {
            val pixel = pixels[index]
            val alpha = Color.alpha(pixel)
            if (alpha == 0) continue
            // getPixels returns un-premultiplied colors.
            val whiteness = min(Color.red(pixel), min(Color.green(pixel), Color.blue(pixel))) / 255f
            pixels[index] = Color.argb(
                alpha,
                blend(targetRed, whiteness),
                blend(targetGreen, whiteness),
                blend(targetBlue, whiteness),
            )
        }
        bitmap.setPixels(pixels, 0, widthPx, 0, 0, widthPx, heightPx)
        return BitmapDrawable(resources, bitmap).apply { isAutoMirrored = drawable.isAutoMirrored }
    }

    private fun blend(channel: Int, whiteness: Float): Int =
        (channel * (1 - whiteness) + 255 * whiteness).roundToInt().coerceIn(0, 255)
}
