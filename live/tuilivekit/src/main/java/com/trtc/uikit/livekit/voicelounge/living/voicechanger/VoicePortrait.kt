package com.trtc.uikit.livekit.voicelounge.living.voicechanger

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.annotation.DrawableRes

/**
 * 立绘裁剪（与 iOS `VoiceChangerArt.portrait` 同算法）。
 *
 * 立绘都是人物半身竖图（2:3），头在上 1/3。直接 CENTER_CROP 会以躯干为中心，把头顶切掉：
 * - [cover]：卡片比例裁剪，竖向锚定顶部（保留 [COVER_TOP_BIAS] 余量），不切头顶；
 * - [avatar]：圆形 / 方形头像，取上半部分以脸为中心的正方形（边长为宽的 [AVATAR_SIDE]），
 *   头顶到圆边留出空隙。
 */
internal object VoicePortrait {
    private const val COVER_TOP_BIAS = 0.08f
    private const val AVATAR_SIDE = 0.78f
    private const val AVATAR_TOP = 0.0f

    private val cache = HashMap<String, Bitmap>()

    fun cover(context: Context, @DrawableRes res: Int, aspect: Float): Bitmap? =
        cached("c:$res:$aspect") {
            val src = decode(context, res) ?: return@cached null
            val w = src.width
            val h = src.height
            if (w.toFloat() / h > aspect) {
                val cw = (h * aspect).toInt().coerceIn(1, w)
                Bitmap.createBitmap(src, (w - cw) / 2, 0, cw, h)
            } else {
                val ch = (w / aspect).toInt().coerceIn(1, h)
                Bitmap.createBitmap(src, 0, ((h - ch) * COVER_TOP_BIAS).toInt(), w, ch)
            }
        }

    fun avatar(context: Context, @DrawableRes res: Int): Bitmap? =
        cached("a:$res") {
            val src = decode(context, res) ?: return@cached null
            val w = src.width
            val h = src.height
            val side = (minOf(w, h) * AVATAR_SIDE).toInt().coerceAtLeast(1)
            val x = (w - side) / 2
            val y = (h * AVATAR_TOP).toInt().coerceIn(0, h - side)
            Bitmap.createBitmap(src, x, y, side, side)
        }

    private fun decode(context: Context, res: Int): Bitmap? =
        runCatching { BitmapFactory.decodeResource(context.resources, res) }.getOrNull()

    private inline fun cached(key: String, make: () -> Bitmap?): Bitmap? {
        cache[key]?.let { return it }
        val bmp = make() ?: return null
        cache[key] = bmp
        return bmp
    }
}
