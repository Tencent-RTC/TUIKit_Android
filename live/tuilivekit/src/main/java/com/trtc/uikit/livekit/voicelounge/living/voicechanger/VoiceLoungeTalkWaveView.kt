package com.trtc.uikit.livekit.voicelounge.living.voicechanger

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.os.SystemClock
import android.view.View
import kotlin.math.PI
import kotlin.math.max
import kotlin.math.sin

/**
 * 「按住试说」声波条。
 *
 * - [Mode.LIVE]：录音中，按实时音量 [pushLevel] 驱动，中间高两边低，持续抖动。
 * - [Mode.STATIC]：录音结束后静止，按录到的音量序列绘制；回放时按 [progress] 从左到右高亮。
 */
internal class VoiceLoungeTalkWaveView(context: Context) : View(context) {
    enum class Mode { LIVE, STATIC }

    private val density = resources.displayMetrics.density
    private val barWidth = 2.5f * density
    private val barGap = 2f * density
    private val minBar = 3f * density
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rect = RectF()

    private var mode = Mode.LIVE
    private var level = 0f
    private var shownLevel = 0f
    private var staticLevels = FloatArray(0)

    /** 条形颜色：已播放 / 未播放（LIVE 模式只用 [activeColor]）。 */
    var activeColor = Color.parseColor("#1A1626")
    var inactiveColor = Color.parseColor("#661A1626")

    /** 回放进度 0~1，仅 STATIC 模式生效。 */
    var progress = 0f
        set(value) {
            field = value.coerceIn(0f, 1f)
            invalidate()
        }

    fun startLive() {
        mode = Mode.LIVE
        level = 0f
        shownLevel = 0f
        progress = 0f
        postInvalidateOnAnimation()
    }

    fun pushLevel(value: Float) {
        level = value.coerceIn(0f, 1f)
    }

    fun showStatic(levels: FloatArray) {
        mode = Mode.STATIC
        staticLevels = levels
        progress = 0f
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        val count = max(1, ((width + barGap) / (barWidth + barGap)).toInt())
        val used = count * barWidth + (count - 1) * barGap
        var x = (width - used) / 2f
        val cy = height / 2f
        if (mode == Mode.LIVE) {
            shownLevel += (level - shownLevel) * 0.35f
            val t = SystemClock.uptimeMillis() / 1000.0
            for (i in 0 until count) {
                val pos = if (count == 1) 0.5 else i.toDouble() / (count - 1)
                val envelope = sin(pos * PI)
                val wobble = 0.55 + 0.45 * sin(t * 9 + i * 0.9)
                val amp = (LIVE_BASELINE + (1 - LIVE_BASELINE) * shownLevel) * envelope * wobble
                val h = minBar + (height - minBar) * amp.toFloat()
                drawBar(canvas, x, cy, h, activeColor)
                x += barWidth + barGap
            }
            postInvalidateOnAnimation()
            return
        }
        for (i in 0 until count) {
            val v = sample(i, count)
            val h = minBar + (height - minBar) * v
            val played = (i + 0.5f) / count <= progress
            drawBar(canvas, x, cy, h, if (played) activeColor else inactiveColor)
            x += barWidth + barGap
        }
    }

    private fun sample(i: Int, count: Int): Float {
        if (staticLevels.isEmpty()) return 0f
        val from = i * staticLevels.size / count
        val to = max(from + 1, (i + 1) * staticLevels.size / count)
        var peak = 0f
        for (k in from until minOf(to, staticLevels.size)) peak = max(peak, staticLevels[k])
        return peak
    }

    private fun drawBar(canvas: Canvas, x: Float, cy: Float, h: Float, color: Int) {
        paint.color = color
        rect.set(x, cy - h / 2, x + barWidth, cy + h / 2)
        canvas.drawRoundRect(rect, barWidth / 2, barWidth / 2, paint)
    }

    private companion object {
        // 静音时也保留一点起伏，让用户知道正在录。
        const val LIVE_BASELINE = 0.15
    }
}
