package io.trtc.tuikit.chat.uikit.components.emojipicker

import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.PixelFormat
import android.graphics.drawable.Drawable
import io.trtc.tuikit.chat.uikit.components.emojipicker.model.Emoji
import io.trtc.tuikit.chat.uikit.components.common.theme.ChatMetrics

/**
 * Inline emoji sizing aligned with WeChat on-device proportions: the visible face is ~1.3x
 * the CJK glyph and the advance ~1.4x, so emoji sit almost edge to edge.
 *
 * The shared emoji assets carry ~5% fully transparent margin plus ~7% soft glow on each
 * side. [trim] crops a fixed-size window so every face fills the slot at the same size.
 * A few assets have decorations (sweat drops, "Zz", sparks) reaching the edge: their window
 * keeps the same size and is only shifted to include the decoration, so they are not drawn
 * smaller than the others. Windows are shared with iOS / Flutter / Harmony.
 */
object EmojiTrim {
    /** Inline emoji in text bubbles and the input field (dp): face ~20, advance 22 under 17sp body. */
    const val INLINE_EMOJI_SIZE_DP = ChatMetrics.CHAT_BUBBLE_INLINE_EMOJI

    /** Single-line summaries (conversation list, merged-forward abstract): emoji ~1.2x the font size. */
    const val SUMMARY_EMOJI_SIZE_RATIO = 1.2f

    private const val DEFAULT_TRIM_RATIO = 0.12f

    /** Default crop window: [x, y, width, height] as fractions of the asset. */
    private val defaultCrop = floatArrayOf(
        DEFAULT_TRIM_RATIO, DEFAULT_TRIM_RATIO, 1f - 2f * DEFAULT_TRIM_RATIO, 1f - 2f * DEFAULT_TRIM_RATIO
    )

    /** Assets whose decorations reach the edge: same-size window, shifted to keep the artwork. */
    private val cropOverrides = mapOf(
        "emoji_11" to floatArrayOf(0.175f, 0.087f, 0.7625f, 0.7578f),
        "emoji_17" to floatArrayOf(0.1375f, 0.1056f, 0.7625f, 0.7578f),
        "emoji_32" to floatArrayOf(0.1111f, 0.1111f, 0.7639f, 0.7639f),
        "emoji_39" to floatArrayOf(0.1181f, 0.1184f, 0.7639f, 0.7237f),
        "emoji_41" to floatArrayOf(0.1842f, 0.0519f, 0.7632f, 0.7532f),
        "emoji_43" to floatArrayOf(0.12f, 0.1f, 0.76f, 0.7125f),
        "emoji_44" to floatArrayOf(0.125f, 0.0921f, 0.7639f, 0.7237f),
        "emoji_53" to floatArrayOf(0.1974f, 0.0563f, 0.7632f, 0.725f),
        "emoji_60" to floatArrayOf(0.1754f, 0.0886f, 0.7135f, 0.7722f)
    )

    /** Crop window [x, y, width, height] (fractions of the asset) for [emoji]. */
    fun cropFor(emoji: Emoji?): FloatArray {
        val url = emoji?.emojiUrl as? String ?: return defaultCrop
        val name = url.substringAfterLast('/').substringBeforeLast('.')
        return cropOverrides[name] ?: defaultCrop
    }

    /** Wraps [drawable] so it fills [sizePx] with the transparent padding cropped. */
    fun trim(drawable: Drawable, emoji: Emoji?, sizePx: Int): Drawable {
        val wrapped = TrimmedEmojiDrawable(drawable, cropFor(emoji))
        wrapped.setBounds(0, 0, sizePx, sizePx)
        return wrapped
    }
}

private class TrimmedEmojiDrawable(
    private val inner: Drawable,
    private val crop: FloatArray
) : Drawable() {

    override fun draw(canvas: Canvas) {
        val b = bounds
        if (b.isEmpty) return
        // Map the crop window onto bounds: the full asset is drawn larger and offset.
        val w = b.width() / crop[2]
        val h = b.height() / crop[3]
        val left = (b.left - crop[0] * w).toInt()
        val top = (b.top - crop[1] * h).toInt()
        inner.setBounds(left, top, left + w.toInt(), top + h.toInt())
        canvas.save()
        canvas.clipRect(b)
        inner.draw(canvas)
        canvas.restore()
    }

    override fun setAlpha(alpha: Int) {
        inner.alpha = alpha
    }

    override fun setColorFilter(colorFilter: ColorFilter?) {
        inner.colorFilter = colorFilter
    }

    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT

    override fun getIntrinsicWidth(): Int = bounds.width()

    override fun getIntrinsicHeight(): Int = bounds.height()
}